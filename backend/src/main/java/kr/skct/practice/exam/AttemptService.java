package kr.skct.practice.exam;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import kr.skct.practice.common.ApiException;
import kr.skct.practice.common.Json;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

@Service
public class AttemptService {
    private final JdbcClient jdbc;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public record Started(UUID id, String token) {}
    public record Question(UUID id, int number, JsonNode content, List<Integer> selected, boolean flagged, boolean multiple) {}
    public record Attempt(UUID id, UUID examId, String title, Instant serverTime, Instant startedAt,
                          Instant deadlineAt, Instant submittedAt, Integer score, List<Question> questions) {}
    public record Review(UUID id, int number, JsonNode content, List<Integer> selected, List<Integer> answers,
                         boolean correct, JsonNode explanation, JsonNode tips) {}
    public record Result(UUID id, String title, int score, int total, Instant submittedAt, List<Review> questions) {}
    private record State(UUID id, UUID examId, String title, Instant startedAt, Instant deadlineAt,
                         Instant submittedAt, Integer score, String tokenHash) {}

    public AttemptService(JdbcClient jdbc, Clock clock) { this.jdbc = jdbc; this.clock = clock; }

    @Transactional
    public Started start(UUID examId) {
        int duration = jdbc.sql("SELECT duration_minutes FROM exams WHERE id = :id").param("id", examId)
                .query(Integer.class).optional().orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "시험을 찾을 수 없습니다."));
        UUID id = UUID.randomUUID();
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = HexFormat.of().formatHex(bytes);
        Instant now = clock.instant();
        jdbc.sql("""
                INSERT INTO attempts(id, exam_id, token_hash, started_at, deadline_at)
                VALUES (:id, :exam, :hash, :start, :deadline)
                """).param("id", id).param("exam", examId).param("hash", hash(token))
                .param("start", java.sql.Timestamp.from(now))
                .param("deadline", java.sql.Timestamp.from(now.plus(duration, ChronoUnit.MINUTES))).update();
        int count = jdbc.sql("""
                INSERT INTO attempt_questions(attempt_id, question_id, question_number, public_content, answers, review_content)
                SELECT :attempt, id, question_number, public_content, answers, review_content
                FROM questions WHERE exam_id = :exam AND ready ORDER BY question_number
                """).param("attempt", id).param("exam", examId).update();
        if (count == 0) throw new ApiException(HttpStatus.CONFLICT, "출제할 수 있는 문항이 없습니다. 문항 검수를 완료해주세요.");
        return new Started(id, token);
    }

    @Transactional
    public Attempt get(UUID id, String token) {
        State state = authorize(id, token);
        if (state.submittedAt() == null && !clock.instant().isBefore(state.deadlineAt())) {
            finish(state);
            state = authorize(id, token);
        }
        List<Question> questions = jdbc.sql("SELECT * FROM attempt_questions WHERE attempt_id = :id ORDER BY question_number")
                .param("id", id).query((rs, n) -> new Question(rs.getObject("question_id", UUID.class), rs.getInt("question_number"),
                        Json.read(rs.getString("public_content")), integers(Json.read(rs.getString("selected"))), rs.getBoolean("flagged"),
                        Json.read(rs.getString("answers")).size() > 1)).list();
        return new Attempt(id, state.examId(), state.title(), clock.instant(), state.startedAt(), state.deadlineAt(), state.submittedAt(), state.score(), questions);
    }

    @Transactional
    public void save(UUID id, String token, UUID questionId, List<Integer> selected, boolean flagged) {
        State state = authorize(id, token);
        if (state.submittedAt() != null || !clock.instant().isBefore(state.deadlineAt())) {
            throw new ApiException(HttpStatus.CONFLICT, "시험이 종료되었습니다. 결과를 확인해주세요.");
        }
        var row = jdbc.sql("SELECT public_content, answers FROM attempt_questions WHERE attempt_id = :id AND question_id = :question")
                .param("id", id).param("question", questionId).query((rs, n) -> List.of(Json.read(rs.getString(1)), Json.read(rs.getString(2))))
                .optional().orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "이 시험의 문항이 아닙니다."));
        Set<Integer> valid = new java.util.HashSet<>();
        for (var choice : row.getFirst().path("choices")) valid.add(choice.path("number").asInt());
        if (selected == null || selected.stream().anyMatch(n -> n == null || !valid.contains(n))
                || (row.get(1).size() == 1 && selected.size() > 1) || selected.size() != selected.stream().distinct().count()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "유효한 보기 번호를 선택해주세요.");
        }
        jdbc.sql("""
                UPDATE attempt_questions SET selected = CAST(:selected AS jsonb), flagged = :flagged
                WHERE attempt_id = :id AND question_id = :question
                """).param("selected", Json.write(selected.stream().sorted().toList())).param("flagged", flagged)
                .param("id", id).param("question", questionId).update();
    }

    @Transactional
    public Result submit(UUID id, String token) {
        State state = authorize(id, token);
        if (state.submittedAt() == null) finish(state);
        return result(id, token);
    }

    @Transactional
    public Result result(UUID id, String token) {
        State state = authorize(id, token);
        if (state.submittedAt() == null && !clock.instant().isBefore(state.deadlineAt())) {
            finish(state);
            state = authorize(id, token);
        }
        if (state.submittedAt() == null) throw new ApiException(HttpStatus.CONFLICT, "시험 제출 후 정답과 해설을 확인할 수 있습니다.");
        List<Review> questions = jdbc.sql("SELECT * FROM attempt_questions WHERE attempt_id = :id ORDER BY question_number")
                .param("id", id).query((rs, n) -> {
                    var selected = integers(Json.read(rs.getString("selected")));
                    var answers = integers(Json.read(rs.getString("answers")));
                    var review = Json.read(rs.getString("review_content"));
                    return new Review(rs.getObject("question_id", UUID.class), rs.getInt("question_number"),
                            Json.read(rs.getString("public_content")), selected, answers, selected.equals(answers),
                            review.path("explanation"), review.path("tips"));
                }).list();
        return new Result(id, state.title(), state.score(), questions.size(), state.submittedAt(), questions);
    }

    private void finish(State state) {
        int score = jdbc.sql("SELECT count(*) FROM attempt_questions WHERE attempt_id = :id AND selected = answers")
                .param("id", state.id()).query(Integer.class).single();
        Instant submitted = clock.instant().isBefore(state.deadlineAt()) ? clock.instant() : state.deadlineAt();
        jdbc.sql("UPDATE attempts SET submitted_at = :submitted, score = :score WHERE id = :id AND submitted_at IS NULL")
                .param("submitted", java.sql.Timestamp.from(submitted)).param("score", score).param("id", state.id()).update();
    }

    private State authorize(UUID id, String token) {
        State state = jdbc.sql("""
                SELECT a.*, e.title FROM attempts a JOIN exams e ON e.id = a.exam_id WHERE a.id = :id FOR UPDATE OF a
                """).param("id", id).query((rs, n) -> new State(id, rs.getObject("exam_id", UUID.class), rs.getString("title"),
                        instant(rs, "started_at"), instant(rs, "deadline_at"), instant(rs, "submitted_at"),
                        rs.getObject("score", Integer.class), rs.getString("token_hash"))).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "응시 기록을 찾을 수 없습니다."));
        if (token == null || token.length() != 64 || !MessageDigest.isEqual(hash(token).getBytes(StandardCharsets.US_ASCII),
                state.tokenHash().getBytes(StandardCharsets.US_ASCII))) {
            throw new ApiException(HttpStatus.FORBIDDEN, "이 응시 기록에 접근할 수 없습니다.");
        }
        return state;
    }

    private static Instant instant(ResultSet rs, String key) throws SQLException {
        var timestamp = rs.getTimestamp(key);
        return timestamp == null ? null : timestamp.toInstant();
    }

    private static List<Integer> integers(JsonNode node) {
        List<Integer> values = new ArrayList<>();
        node.forEach(value -> values.add(value.asInt()));
        return values.stream().sorted().toList();
    }

    private static String hash(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) { throw new IllegalStateException(exception); }
    }
}

