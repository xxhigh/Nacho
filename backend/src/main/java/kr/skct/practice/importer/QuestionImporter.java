package kr.skct.practice.importer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import kr.skct.practice.common.ApiException;
import kr.skct.practice.common.Json;
import kr.skct.practice.exam.QuestionClassifier;
import kr.skct.practice.exam.ReviewedQuestionClassifications;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class QuestionImporter implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(QuestionImporter.class);
    private final JdbcClient jdbc;
    private final ContentNormalizer normalizer;
    private final TransactionTemplate transaction;
    private final Path source;
    private final boolean autoImport;
    private final int duration;

    public record Report(int exams, int imported, int needsReview, List<String> errors) {}

    public QuestionImporter(JdbcClient jdbc, ContentNormalizer normalizer, TransactionTemplate transaction,
            @Value("${app.source-directory}") String source,
            @Value("${app.import-on-startup}") boolean autoImport,
            @Value("${app.exam-duration-minutes}") int duration) {
        this.jdbc = jdbc;
        this.normalizer = normalizer;
        this.transaction = transaction;
        this.source = Path.of(source).toAbsolutePath().normalize();
        this.autoImport = autoImport;
        if (duration < 1 || duration > 1440) throw new IllegalArgumentException("Exam duration must be 1–1440 minutes");
        this.duration = duration;
    }

    @Override
    public void run(ApplicationArguments args) throws IOException {
        if (autoImport) log.info("Question import: {}", importAll());
    }

    public synchronized Report importAll() throws IOException {
        if (!Files.isDirectory(source)) throw new ApiException(HttpStatus.BAD_REQUEST, "문항 원본 폴더가 없습니다. QUESTION_SOURCE 설정을 확인해주세요.");
        int exams = 0, imported = 0, review = 0;
        List<String> errors = new ArrayList<>();
        List<Path> folders;
        try (var stream = Files.list(source)) { folders = stream.filter(Files::isDirectory).sorted().toList(); }
        for (Path folder : folders) {
            if (Files.isSymbolicLink(folder)) continue;
            List<Path> records;
            try (var stream = Files.list(folder)) {
                records = stream.filter(p -> p.getFileName().toString().matches("[0-9]+"))
                        .filter(p -> !Files.isSymbolicLink(p)).map(p -> p.resolve("source.json"))
                        .filter(Files::isRegularFile).sorted().toList();
            }
            if (records.isEmpty()) continue;
            String key = folder.getFileName().toString();
            try {
                int[] counts = transaction.execute(status -> importExam(key, records));
                exams++;
                imported += counts[0];
                review += counts[1];
            } catch (RuntimeException exception) {
                log.warn("Import rolled back for {}", key, exception);
                errors.add(key + ": 가져오기 실패. 서버 로그를 확인해주세요.");
            }
        }
        return new Report(exams, imported, review, errors);
    }

    private int[] importExam(String key, List<Path> records) {
        // Also serializes imports across multiple server processes sharing the same database.
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtext(:key))").param("key", "import:" + key).query((rs, n) -> 0).list();
        jdbc.sql("""
                INSERT INTO exams(id, source_key, title, duration_minutes) VALUES (:id, :key, :title, :duration)
                ON CONFLICT (source_key) DO UPDATE SET title = excluded.title, duration_minutes = excluded.duration_minutes
                """)
                .param("id", UUID.randomUUID()).param("key", key).param("title", title(key)).param("duration", duration).update();
        UUID examId = jdbc.sql("SELECT id FROM exams WHERE source_key = :key").param("key", key).query(UUID.class).single();
        // Removed/invalid source rows must not remain publishable after re-import.
        jdbc.sql("UPDATE questions SET ready = false, issues = '[\"원본 재검수 필요\"]'::jsonb WHERE exam_id = :id").param("id", examId).update();
        int imported = 0, review = 0;
        for (Path file : records) {
            try {
                if (!file.toRealPath().startsWith(source.toRealPath()) || Files.size(file) > 5 * 1024 * 1024) {
                    throw new IOException("Invalid source file");
                }
                int number = Integer.parseInt(file.getParent().getFileName().toString());
                var raw = Json.read(Files.readString(file));
                var normalized = normalizer.normalize(raw, file.getParent(), number);
                boolean ready = normalized.issues().isEmpty();
                var reviewedClassification = ReviewedQuestionClassifications.find(key, number);
                var classification = reviewedClassification != null ? reviewedClassification.classification()
                        : QuestionClassifier.classify(number, normalized.content().question().text(),
                        normalized.content().passage().text(), normalized.review().explanation().text());
                jdbc.sql("""
                        INSERT INTO questions(id, exam_id, question_number, public_content, answers, review_content, source_record,
                                              ready, issues, subject_key, question_type_key, classification_source)
                        VALUES (:id, :exam, :number, CAST(:content AS jsonb), CAST(:answers AS jsonb), CAST(:review AS jsonb),
                                CAST(:source AS jsonb), :ready, CAST(:issues AS jsonb), :subject, :questionType, :classificationSource)
                        ON CONFLICT (exam_id, question_number) DO UPDATE SET public_content = excluded.public_content,
                        answers = excluded.answers, review_content = excluded.review_content, source_record = excluded.source_record,
                        ready = excluded.ready, issues = excluded.issues, subject_key = excluded.subject_key,
                        question_type_key = CASE WHEN questions.classification_source = 'MANUAL'
                                                 THEN questions.question_type_key ELSE excluded.question_type_key END,
                        classification_source = CASE WHEN questions.classification_source = 'MANUAL'
                                                     THEN 'MANUAL' ELSE excluded.classification_source END
                        """).param("id", UUID.randomUUID()).param("exam", examId).param("number", number)
                        .param("content", Json.write(normalized.content())).param("answers", Json.write(normalized.answers()))
                        .param("review", Json.write(normalized.review())).param("source", raw.toString())
                        .param("ready", ready).param("issues", Json.write(normalized.issues()))
                        .param("subject", classification.subjectKey()).param("questionType", classification.typeKey())
                        .param("classificationSource", reviewedClassification != null ? "MANUAL" : "AUTO").update();
                imported++;
                if (!ready) review++;
            } catch (IOException | IllegalArgumentException exception) {
                throw new IllegalStateException("Invalid source: " + file, exception);
            }
        }
        return new int[]{imported, review};
    }

    static String title(String key) {
        var match = java.util.regex.Pattern.compile("(\\d{4})_(상|하)_(\\d+)").matcher(key);
        if (!match.matches()) return key;
        return match.group(1) + " " + (match.group(2).equals("상") ? "상반기" : "하반기") + " 모의고사 " + match.group(3) + "회";
    }
}
