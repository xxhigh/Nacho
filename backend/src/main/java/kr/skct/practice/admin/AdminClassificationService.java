package kr.skct.practice.admin;

import java.util.List;
import java.util.UUID;
import kr.skct.practice.common.ApiException;
import kr.skct.practice.common.Json;
import kr.skct.practice.exam.QuestionTaxonomy;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

@Service
public class AdminClassificationService {
    public record TypeOption(String key, String name) {}
    public record Question(UUID id, String title, String sourceKey, int number, String subjectKey,
                           String subjectName, JsonNode content, List<TypeOption> types) {}
    public record Page(int total, List<Question> questions) {}

    private final JdbcClient jdbc;

    public AdminClassificationService(JdbcClient jdbc) { this.jdbc = jdbc; }

    public Page unclassified(String requestedSubject, int requestedLimit) {
        String subjectKey = requestedSubject == null ? "" : requestedSubject.trim();
        if (!subjectKey.isEmpty() && QuestionTaxonomy.subject(subjectKey) == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "지원하지 않는 과목입니다.");
        }
        int limit = Math.min(Math.max(requestedLimit, 1), 100);
        String filter = """
                q.ready AND q.question_type_key IS NULL AND q.subject_key <> 'sequence-reasoning'
                AND (:subject = '' OR q.subject_key = :subject)
                """;
        int total = jdbc.sql("SELECT count(*) FROM questions q WHERE " + filter)
                .param("subject", subjectKey).query(Integer.class).single();
        var questions = jdbc.sql("""
                SELECT q.id, e.title, e.source_key, q.question_number, q.subject_key, q.public_content::text AS content
                FROM questions q JOIN exams e ON e.id = q.exam_id
                WHERE
                """ + filter + """
                ORDER BY e.source_key DESC, q.question_number
                LIMIT :limit
                """).param("subject", subjectKey).param("limit", limit).query((rs, n) -> {
                    var subject = QuestionTaxonomy.subject(rs.getString("subject_key"));
                    var types = subject.types().stream().map(type -> new TypeOption(type.key(), type.name())).toList();
                    return new Question(rs.getObject("id", UUID.class), rs.getString("title"),
                            rs.getString("source_key"), rs.getInt("question_number"), subject.key(), subject.name(),
                            Json.read(rs.getString("content")), types);
                }).list();
        return new Page(total, questions);
    }

    @Transactional
    public void classify(UUID questionId, String typeKey) {
        String subjectKey = jdbc.sql("""
                SELECT subject_key FROM questions
                WHERE id = :id AND ready AND question_type_key IS NULL
                """).param("id", questionId).query(String.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "분류할 미분류 문항을 찾을 수 없습니다."));
        var subject = QuestionTaxonomy.subject(subjectKey);
        var type = QuestionTaxonomy.type(subject, typeKey);
        if (type == null) throw new ApiException(HttpStatus.BAD_REQUEST, "선택한 과목에 없는 문제 유형입니다.");
        jdbc.sql("""
                UPDATE questions SET question_type_key = :type, classification_source = 'MANUAL'
                WHERE id = :id
                """).param("type", type.key()).param("id", questionId).update();
    }
}
