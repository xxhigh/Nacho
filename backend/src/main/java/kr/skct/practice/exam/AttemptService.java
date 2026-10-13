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
import java.util.Objects;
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
    public record Question(UUID id, int number, Integer sourceNumber, String sourceTitle, JsonNode content,
                           List<Integer> selected, boolean flagged, boolean multiple, Instant openedAt, Instant completedAt,
                           Long elapsedMillis, Long fastestElapsedMillis, long pausedMillis) {}
    public record Section(int number, String key, String name, int firstQuestion, int lastQuestion,
                          int questionCount, int answeredCount, String status) {}
    public record Attempt(UUID id, UUID examId, String mode, String title, Instant serverTime, Instant startedAt,
                          Instant deadlineAt, Instant sectionStartedAt, Instant sectionDeadlineAt,
                          int sectionDurationMinutes, int currentSection, String currentSectionName,
                          int totalQuestions, int answeredCount, Instant submittedAt, Integer score,
                          List<Section> sections, List<Question> questions,
                          UUID reviewQuestionId, Instant reviewOpenedAt) {}
    public record QuestionTiming(Instant serverTime, Instant openedAt, Instant completedAt, Long elapsedMillis) {}
    public record QuestionReview(Instant serverTime, Instant reviewOpenedAt, List<Integer> answers,
                                 JsonNode explanation, JsonNode tips) {}
    public record ReviewClosed(Instant serverTime, Instant deadlineAt, Instant sectionStartedAt, Instant sectionDeadlineAt,
                               long pausedMillis) {}
    public record Status(UUID id, Instant submittedAt, Integer score) {}
    public record Review(UUID id, int number, Integer sourceNumber, String sourceTitle, JsonNode content,
                         List<Integer> selected, List<Integer> answers,
                         boolean correct, JsonNode explanation, JsonNode tips, Long elapsedMillis) {}
    public record Result(UUID id, String mode, String title, int score, int total, Instant submittedAt, List<Review> questions) {}
    private record State(UUID id, UUID examId, String mode, String title, Instant startedAt, Instant deadlineAt,
                         int currentSection, Instant sectionStartedAt, Instant submittedAt,
                         Integer score, String tokenHash, UUID userId, UUID reviewQuestionId, Instant reviewOpenedAt) {}
    private record TimedQuestion(int number, Instant openedAt, Instant completedAt, Long elapsedMillis, boolean answered) {}
    private record Answerable(int number, JsonNode content, JsonNode answers) {}
    private record SectionCount(int number, int questions, int answered) {}

    public AttemptService(JdbcClient jdbc, Clock clock) { this.jdbc = jdbc; this.clock = clock; }

    @Transactional
    public Started start(UUID examId, UUID userId) {
        return start(examId, userId, "EXAM");
    }

    @Transactional
    public Started start(UUID examId, UUID userId, String mode) {
        if (!Set.of("EXAM", "EXAM_PRACTICE").contains(mode)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "지원하지 않는 시험 모드입니다.");
        }
        boolean exists = jdbc.sql("SELECT EXISTS(SELECT 1 FROM exams WHERE id = :id)").param("id", examId)
                .query(Boolean.class).single();
        if (!exists) throw new ApiException(HttpStatus.NOT_FOUND, "시험을 찾을 수 없습니다.");
        UUID id = UUID.randomUUID();
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = HexFormat.of().formatHex(bytes);
        Instant now = clock.instant();
        jdbc.sql("""
                INSERT INTO attempts(id, exam_id, user_id, token_hash, started_at, deadline_at, current_section, section_started_at, attempt_mode)
                VALUES (:id, :exam, :userId, :hash, :start, :deadline, 1, :sectionStart, :mode)
                """).param("id", id).param("exam", examId).param("userId", userId).param("hash", hash(token))
                .param("start", java.sql.Timestamp.from(now))
                .param("sectionStart", mode.equals("EXAM_PRACTICE") ? null : java.sql.Timestamp.from(now))
                .param("mode", mode)
                .param("deadline", java.sql.Timestamp.from(now.plus(ExamSections.TOTAL_DURATION_MINUTES, ChronoUnit.MINUTES))).update();
        int count = jdbc.sql("""
                INSERT INTO attempt_questions(attempt_id, question_id, question_number, public_content, answers,
                                              review_content, source_question_number, source_exam_title)
                SELECT :attempt, q.id, q.question_number, q.public_content, q.answers, q.review_content,
                       q.question_number, e.title
                FROM questions q JOIN exams e ON e.id = q.exam_id
                WHERE q.exam_id = :exam AND q.ready ORDER BY q.question_number
                """).param("attempt", id).param("exam", examId).update();
        if (count == 0) throw new ApiException(HttpStatus.CONFLICT, "출제할 수 있는 문항이 없습니다. 문항 검수를 완료해주세요.");
        return new Started(id, token);
    }

    @Transactional
    public Started startPractice(String subjectKey, String typeKey, int requestedCount, UUID userId) {
        var subject = QuestionTaxonomy.subject(subjectKey);
        if (subject == null) throw new ApiException(HttpStatus.BAD_REQUEST, "지원하지 않는 과목입니다.");
        boolean unclassified = QuestionTaxonomy.UNCLASSIFIED_TYPE_KEY.equals(typeKey);
        if (unclassified && subject.types().isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "이 과목은 미분류 유형 연습을 제공하지 않습니다.");
        }
        var type = typeKey == null || typeKey.isBlank() || unclassified ? null : QuestionTaxonomy.type(subject, typeKey);
        if (typeKey != null && !typeKey.isBlank() && !unclassified && type == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "선택한 과목에 없는 문제 유형입니다.");
        }
        String filterMode = unclassified ? "UNCLASSIFIED" : type == null ? "ALL" : "TYPE";
        String selectedTypeKey = unclassified ? QuestionTaxonomy.UNCLASSIFIED_TYPE_KEY : type == null ? null : type.key();
        int count = Math.min(Math.max(requestedCount, 1), 100);
        int available = jdbc.sql("""
                SELECT count(*) FROM questions
                WHERE ready AND subject_key = :subject
                  AND (:filterMode = 'ALL'
                       OR (:filterMode = 'UNCLASSIFIED' AND question_type_key IS NULL)
                       OR (:filterMode = 'TYPE' AND question_type_key = :questionType))
                """).param("subject", subject.key()).param("filterMode", filterMode).param("questionType", selectedTypeKey)
                .query(Integer.class).single();
        if (available == 0) throw new ApiException(HttpStatus.CONFLICT,
                filterMode.equals("ALL") ? "이 과목에 출제 가능한 문항이 없습니다." : "이 유형으로 분류된 문항이 없습니다.");

        UUID id = UUID.randomUUID();
        String token = token();
        Instant now = clock.instant();
        String title = subject.name() + (unclassified ? " · 미분류" : type == null ? " 과목 연습" : " · " + type.name());
        jdbc.sql("""
                INSERT INTO attempts(id, exam_id, user_id, token_hash, started_at, deadline_at,
                                     current_section, section_started_at, attempt_mode, practice_title,
                                     practice_subject_key, practice_type_key)
                VALUES (:id, NULL, :userId, :hash, :start, :deadline, 1, :start, 'PRACTICE', :title, :subject, :questionType)
                """).param("id", id).param("userId", userId).param("hash", hash(token))
                .param("start", java.sql.Timestamp.from(now)).param("deadline", java.sql.Timestamp.from(now.plus(365, ChronoUnit.DAYS)))
                .param("title", title).param("subject", subject.key()).param("questionType", selectedTypeKey).update();
        int inserted = jdbc.sql("""
                INSERT INTO attempt_questions(attempt_id, question_id, question_number, public_content, answers,
                                              review_content, source_question_number, source_exam_title)
                SELECT :attempt, picked.id, row_number() OVER (ORDER BY picked.random_order)::integer,
                       picked.public_content, picked.answers, picked.review_content, picked.question_number, picked.exam_title
                FROM (
                    SELECT q.*, e.title AS exam_title, random() AS random_order
                    FROM questions q JOIN exams e ON e.id = q.exam_id
                    WHERE q.ready AND q.subject_key = :subject
                      AND (:filterMode = 'ALL'
                           OR (:filterMode = 'UNCLASSIFIED' AND q.question_type_key IS NULL)
                           OR (:filterMode = 'TYPE' AND q.question_type_key = :questionType))
                    ORDER BY random_order LIMIT :limit
                ) picked
                """).param("attempt", id).param("subject", subject.key())
                .param("filterMode", filterMode).param("questionType", selectedTypeKey)
                .param("limit", Math.min(count, available)).update();
        if (inserted == 0) throw new ApiException(HttpStatus.CONFLICT, "연습 문항을 구성하지 못했습니다.");
        return new Started(id, token);
    }

    @Transactional
    public Attempt get(UUID id, String token, UUID userId) {
        State state = advanceExpiredSections(authorize(id, token, userId));
        boolean practice = state.mode().equals("PRACTICE");
        var definition = practice ? new ExamSections.Definition(1, "practice", state.title(), 1, Integer.MAX_VALUE)
                : ExamSections.byNumber(state.currentSection());
        List<Question> questions = jdbc.sql("""
                SELECT aq.*,
                       (SELECT min(previous.elapsed_millis)
                        FROM attempt_questions previous JOIN attempts history ON history.id = previous.attempt_id
                        WHERE previous.question_id = aq.question_id AND history.id <> :id
                          AND history.user_id IS NOT DISTINCT FROM :userId
                          AND previous.completed_at IS NOT NULL AND previous.selected <> '[]'::jsonb
                       ) AS fastest_elapsed_millis
                FROM attempt_questions aq
                WHERE aq.attempt_id = :id AND aq.question_number BETWEEN :first AND :last
                ORDER BY aq.question_number
                """).param("id", id).param("userId", userId).param("first", definition.firstQuestion()).param("last", definition.lastQuestion())
                .query((rs, n) -> new Question(rs.getObject("question_id", UUID.class), rs.getInt("question_number"),
                        rs.getObject("source_question_number", Integer.class), rs.getString("source_exam_title"),
                        Json.read(rs.getString("public_content")), integers(Json.read(rs.getString("selected"))), rs.getBoolean("flagged"),
                        Json.read(rs.getString("answers")).size() > 1, instant(rs, "opened_at"), instant(rs, "completed_at"),
                        rs.getObject("elapsed_millis", Long.class), rs.getObject("fastest_elapsed_millis", Long.class),
                        rs.getLong("paused_millis"))).list();
        if (practice) {
            int answered = (int) questions.stream().filter(value -> !value.selected().isEmpty()).count();
            var sections = List.of(new Section(1, "practice", state.title(), 1, questions.size(),
                    questions.size(), answered, "current"));
            return new Attempt(id, null, state.mode(), state.title(), clock.instant(), state.startedAt(), state.deadlineAt(),
                    state.sectionStartedAt(), state.deadlineAt(), 0, 1, state.title(), questions.size(), answered,
                    state.submittedAt(), state.score(), sections, questions,
                    state.reviewQuestionId(), state.reviewOpenedAt());
        }
        List<SectionCount> counts = jdbc.sql("""
                SELECT ((question_number - 1) / 20 + 1)::integer AS section_number,
                       count(*)::integer AS question_count,
                       count(*) FILTER (WHERE selected <> '[]'::jsonb)::integer AS answered_count
                FROM attempt_questions WHERE attempt_id = :id AND question_number BETWEEN 1 AND 100
                GROUP BY section_number ORDER BY section_number
                """).param("id", id).query((rs, n) -> new SectionCount(rs.getInt("section_number"),
                        rs.getInt("question_count"), rs.getInt("answered_count"))).list();
        List<Section> sections = ExamSections.ALL.stream().map(section -> {
            var count = counts.stream().filter(value -> value.number() == section.number()).findFirst()
                    .orElse(new SectionCount(section.number(), 0, 0));
            String status = state.submittedAt() != null || section.number() < state.currentSection() ? "completed"
                    : section.number() == state.currentSection() ? "current" : "locked";
            return new Section(section.number(), section.key(), section.name(), section.firstQuestion(), section.lastQuestion(),
                    count.questions(), count.answered(), status);
        }).toList();
        int total = counts.stream().mapToInt(SectionCount::questions).sum();
        int answered = counts.stream().mapToInt(SectionCount::answered).sum();
        Instant sectionDeadline = state.sectionStartedAt() == null ? null
                : state.sectionStartedAt().plus(ExamSections.DURATION_MINUTES, ChronoUnit.MINUTES);
        return new Attempt(id, state.examId(), state.mode(), state.title(), clock.instant(), state.startedAt(), state.deadlineAt(),
                state.sectionStartedAt(), sectionDeadline, ExamSections.DURATION_MINUTES, state.currentSection(), definition.name(),
                total, answered, state.submittedAt(), state.score(), sections,
                state.sectionStartedAt() == null ? List.of() : questions,
                state.reviewQuestionId(), state.reviewOpenedAt());
    }

    @Transactional
    public QuestionTiming startQuestion(UUID id, String token, UUID questionId, UUID userId) {
        State state = advanceExpiredSections(resumeReview(authorize(id, token, userId)));
        currentTimedQuestion(state, questionId);
        jdbc.sql("UPDATE attempt_questions SET opened_at = :opened WHERE attempt_id = :id AND question_id = :question AND opened_at IS NULL")
                .param("opened", java.sql.Timestamp.from(clock.instant())).param("id", id).param("question", questionId).update();
        return timing(timedQuestion(id, questionId));
    }

    @Transactional
    public QuestionTiming completeQuestion(UUID id, String token, UUID questionId, UUID userId) {
        State state = advanceExpiredSections(resumeReview(authorize(id, token, userId)));
        TimedQuestion question = currentTimedQuestion(state, questionId);
        if (question.openedAt() == null || !question.answered()) {
            throw new ApiException(HttpStatus.CONFLICT, "문제를 시작하고 답안을 선택한 후 풀이 시간을 저장할 수 있습니다.");
        }
        finalizeQuestionTiming(id, questionId, clock.instant());
        return timing(timedQuestion(id, questionId));
    }

    @Transactional
    public QuestionReview openReview(UUID id, String token, UUID questionId, UUID userId) {
        State authorized = authorize(id, token, userId);
        if (authorized.mode().equals("EXAM")) {
            throw new ApiException(HttpStatus.FORBIDDEN, "실전 모의고사에서는 제출 후 정답과 해설을 확인할 수 있습니다.");
        }
        State state = advanceExpiredSections(questionId.equals(authorized.reviewQuestionId()) ? authorized : resumeReview(authorized));
        currentTimedQuestion(state, questionId);
        Instant opened = state.reviewOpenedAt() != null ? state.reviewOpenedAt() : clock.instant();
        jdbc.sql("UPDATE attempts SET review_question_id = :question, review_opened_at = :opened WHERE id = :id")
                .param("question", questionId).param("opened", java.sql.Timestamp.from(opened)).param("id", id).update();
        return jdbc.sql("SELECT answers, review_content FROM attempt_questions WHERE attempt_id = :id AND question_id = :question")
                .param("id", id).param("question", questionId).query((rs, n) -> {
                    var review = Json.read(rs.getString("review_content"));
                    return new QuestionReview(clock.instant(), opened, integers(Json.read(rs.getString("answers"))),
                            review.path("explanation"), review.path("tips"));
                }).single();
    }

    @Transactional
    public ReviewClosed closeReview(UUID id, String token, UUID questionId, UUID userId) {
        State state = advanceExpiredSections(resumeReview(authorize(id, token, userId)));
        long paused = jdbc.sql("SELECT paused_millis FROM attempt_questions WHERE attempt_id = :id AND question_id = :question")
                .param("id", id).param("question", questionId).query(Long.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "이 시험의 문항이 아닙니다."));
        Instant sectionDeadline = state.mode().equals("PRACTICE") ? state.deadlineAt() : state.sectionStartedAt() == null ? null
                : state.sectionStartedAt().plus(ExamSections.DURATION_MINUTES, ChronoUnit.MINUTES);
        return new ReviewClosed(clock.instant(), state.deadlineAt(), state.sectionStartedAt(), sectionDeadline, paused);
    }

    /** Ends an open answer review, excluding its duration from the question time and the section clock. */
    private State resumeReview(State state) {
        if (state.reviewOpenedAt() == null) return state;
        long paused = Math.max(0, ChronoUnit.MILLIS.between(state.reviewOpenedAt(), clock.instant()));
        jdbc.sql("""
                UPDATE attempt_questions SET paused_millis = paused_millis + :paused
                WHERE attempt_id = :id AND question_id = :question AND opened_at IS NOT NULL AND completed_at IS NULL
                """).param("paused", paused).param("id", state.id()).param("question", state.reviewQuestionId()).update();
        jdbc.sql("""
                UPDATE attempts SET review_question_id = NULL, review_opened_at = NULL,
                    section_started_at = CASE WHEN attempt_mode = 'PRACTICE' THEN section_started_at
                                              ELSE section_started_at + :paused * interval '1 millisecond' END,
                    deadline_at = CASE WHEN attempt_mode = 'PRACTICE' THEN deadline_at
                                       ELSE deadline_at + :paused * interval '1 millisecond' END
                WHERE id = :id
                """).param("paused", paused).param("id", state.id()).update();
        return authorize(state.id(), null, state.userId(), state.tokenHash());
    }

    private QuestionTiming timing(TimedQuestion question) {
        return new QuestionTiming(clock.instant(), question.openedAt(), question.completedAt(), question.elapsedMillis());
    }

    private TimedQuestion timedQuestion(UUID id, UUID questionId) {
        return jdbc.sql("""
                SELECT question_number, opened_at, completed_at, elapsed_millis, selected <> '[]'::jsonb AS answered
                FROM attempt_questions WHERE attempt_id = :id AND question_id = :question
                """).param("id", id).param("question", questionId)
                .query((rs, n) -> new TimedQuestion(rs.getInt("question_number"), instant(rs, "opened_at"),
                        instant(rs, "completed_at"), rs.getObject("elapsed_millis", Long.class), rs.getBoolean("answered")))
                .optional().orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "이 시험의 문항이 아닙니다."));
    }

    private TimedQuestion currentTimedQuestion(State state, UUID questionId) {
        if (state.submittedAt() != null) throw new ApiException(HttpStatus.CONFLICT, "시험이 종료되었습니다. 결과를 확인해주세요.");
        requireSectionStarted(state);
        TimedQuestion question = timedQuestion(state.id(), questionId);
        if (!state.mode().equals("PRACTICE") && !ExamSections.byNumber(state.currentSection()).contains(question.number())) {
            throw new ApiException(HttpStatus.CONFLICT, "현재 영역의 문항만 풀이 시간을 측정할 수 있습니다.");
        }
        return question;
    }

    private void finalizeQuestionTiming(UUID id, UUID questionId, Instant completed) {
        jdbc.sql("""
                UPDATE attempt_questions
                SET completed_at = GREATEST(opened_at, CAST(:completed AS timestamptz)),
                    elapsed_millis = GREATEST(0, floor(extract(epoch FROM (CAST(:completed AS timestamptz) - opened_at)) * 1000)::bigint - paused_millis)
                WHERE attempt_id = :id AND (CAST(:question AS uuid) IS NULL OR question_id = :question)
                  AND opened_at IS NOT NULL AND completed_at IS NULL AND selected <> '[]'::jsonb
                """).param("completed", java.sql.Timestamp.from(completed)).param("id", id)
                .param("question", questionId).update();
    }

    @Transactional
    public void save(UUID id, String token, UUID questionId, List<Integer> selected, boolean flagged, UUID userId) {
        State state = advanceExpiredSections(resumeReview(authorize(id, token, userId)));
        if (state.submittedAt() != null) {
            throw new ApiException(HttpStatus.CONFLICT, "시험이 종료되었습니다. 결과를 확인해주세요.");
        }
        requireSectionStarted(state);
        var row = jdbc.sql("SELECT question_number, public_content, answers FROM attempt_questions WHERE attempt_id = :id AND question_id = :question")
                .param("id", id).param("question", questionId).query((rs, n) -> new Answerable(rs.getInt("question_number"),
                        Json.read(rs.getString("public_content")), Json.read(rs.getString("answers"))))
                .optional().orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "이 시험의 문항이 아닙니다."));
        if (!state.mode().equals("PRACTICE") && !ExamSections.byNumber(state.currentSection()).contains(row.number())) {
            throw new ApiException(HttpStatus.CONFLICT, "현재 영역의 문항만 저장할 수 있습니다. 다음 영역을 확인해주세요.");
        }
        Set<Integer> valid = new java.util.HashSet<>();
        for (var choice : row.content().path("choices")) valid.add(choice.path("number").asInt());
        if (selected == null || selected.stream().anyMatch(n -> n == null || !valid.contains(n))
                || (row.answers().size() == 1 && selected.size() > 1) || selected.size() != selected.stream().distinct().count()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "유효한 보기 번호를 선택해주세요.");
        }
        jdbc.sql("""
                UPDATE attempt_questions SET selected = CAST(:selected AS jsonb), flagged = :flagged
                WHERE attempt_id = :id AND question_id = :question
                """).param("selected", Json.write(selected.stream().sorted().toList())).param("flagged", flagged)
                .param("id", id).param("question", questionId).update();
    }

    @Transactional
    public Status status(UUID id, String token, UUID userId) {
        State state = advanceExpiredSections(authorize(id, token, userId));
        return new Status(state.id(), state.submittedAt(), state.score());
    }

    @Transactional
    public void completeSection(UUID id, String token, int section, UUID userId) {
        State state = advanceExpiredSections(resumeReview(authorize(id, token, userId)));
        if (state.submittedAt() != null) throw new ApiException(HttpStatus.CONFLICT, "시험이 종료되었습니다. 결과를 확인해주세요.");
        if (section < state.currentSection()) return; // A retried request is idempotent.
        if (section != state.currentSection() || section >= ExamSections.ALL.size()) {
            throw new ApiException(HttpStatus.CONFLICT, "현재 영역만 제출할 수 있습니다.");
        }
        requireSectionStarted(state);
        finalizeQuestionTiming(id, null, clock.instant());
        jdbc.sql("UPDATE attempts SET current_section = current_section + 1, section_started_at = :started WHERE id = :id")
                .param("started", state.mode().equals("EXAM_PRACTICE") ? null : java.sql.Timestamp.from(clock.instant()))
                .param("id", id).update();
    }

    @Transactional
    public void startSection(UUID id, String token, int section, UUID userId) {
        State state = advanceExpiredSections(authorize(id, token, userId));
        if (state.submittedAt() != null) throw new ApiException(HttpStatus.CONFLICT, "시험이 종료되었습니다. 결과를 확인해주세요.");
        if (!state.mode().equals("EXAM_PRACTICE") || section != state.currentSection()) {
            throw new ApiException(HttpStatus.CONFLICT, "연습 모드의 현재 영역만 시작할 수 있습니다.");
        }
        if (state.sectionStartedAt() != null) return;
        Instant now = clock.instant();
        jdbc.sql("UPDATE attempts SET section_started_at = :started, deadline_at = :deadline WHERE id = :id")
                .param("started", java.sql.Timestamp.from(now))
                .param("deadline", java.sql.Timestamp.from(now.plus(
                        (long) (ExamSections.ALL.size() - section + 1) * ExamSections.DURATION_MINUTES, ChronoUnit.MINUTES)))
                .param("id", id).update();
    }

    private void requireSectionStarted(State state) {
        if (state.sectionStartedAt() == null) {
            throw new ApiException(HttpStatus.CONFLICT, "영역 시작 버튼을 눌러주세요.");
        }
    }

    @Transactional
    public Result submit(UUID id, String token, UUID userId) {
        State state = advanceExpiredSections(resumeReview(authorize(id, token, userId)));
        if (state.submittedAt() == null) finish(state, clock.instant());
        return result(id, token, userId);
    }

    @Transactional
    public Result result(UUID id, String token, UUID userId) {
        State state = advanceExpiredSections(authorize(id, token, userId));
        if (state.submittedAt() == null) throw new ApiException(HttpStatus.CONFLICT, "시험 제출 후 정답과 해설을 확인할 수 있습니다.");
        List<Review> questions = jdbc.sql("SELECT * FROM attempt_questions WHERE attempt_id = :id ORDER BY question_number")
                .param("id", id).query((rs, n) -> {
                    var selected = integers(Json.read(rs.getString("selected")));
                    var answers = integers(Json.read(rs.getString("answers")));
                    var review = Json.read(rs.getString("review_content"));
                    return new Review(rs.getObject("question_id", UUID.class), rs.getInt("question_number"),
                            rs.getObject("source_question_number", Integer.class), rs.getString("source_exam_title"),
                            Json.read(rs.getString("public_content")), selected, answers, selected.equals(answers),
                            review.path("explanation"), review.path("tips"), rs.getObject("elapsed_millis", Long.class));
                }).list();
        return new Result(id, state.mode(), state.title(), state.score(), questions.size(), state.submittedAt(), questions);
    }

    private State advanceExpiredSections(State state) {
        if (state.mode().equals("PRACTICE") || state.sectionStartedAt() == null) return state;
        if (state.reviewOpenedAt() != null) return state; // Timers are paused while an answer review is open.
        while (state.submittedAt() == null) {
            Instant sectionDeadline = state.sectionStartedAt().plus(ExamSections.DURATION_MINUTES, ChronoUnit.MINUTES);
            if (clock.instant().isBefore(sectionDeadline)) return state;
            if (state.currentSection() == ExamSections.ALL.size()) {
                finish(state, sectionDeadline);
                return authorize(state.id(), null, state.userId(), state.tokenHash());
            }
            finalizeQuestionTiming(state.id(), null, sectionDeadline);
            jdbc.sql("UPDATE attempts SET current_section = current_section + 1, section_started_at = :started WHERE id = :id")
                    .param("started", state.mode().equals("EXAM_PRACTICE") ? null : java.sql.Timestamp.from(sectionDeadline))
                    .param("id", state.id()).update();
            state = authorize(state.id(), null, state.userId(), state.tokenHash());
            if (state.sectionStartedAt() == null) return state;
        }
        return state;
    }

    private void finish(State state, Instant submitted) {
        finalizeQuestionTiming(state.id(), null, submitted);
        int score = jdbc.sql("SELECT count(*) FROM attempt_questions WHERE attempt_id = :id AND selected = answers")
                .param("id", state.id()).query(Integer.class).single();
        jdbc.sql("UPDATE attempts SET submitted_at = :submitted, score = :score WHERE id = :id AND submitted_at IS NULL")
                .param("submitted", java.sql.Timestamp.from(submitted)).param("score", score).param("id", state.id()).update();
    }

    private State authorize(UUID id, String token, UUID userId) {
        return authorize(id, token, userId, null);
    }

    private State authorize(UUID id, String token, UUID userId, String trustedHash) {
        State state = jdbc.sql("""
                SELECT a.*, COALESCE(a.practice_title, e.title) AS resolved_title
                FROM attempts a LEFT JOIN exams e ON e.id = a.exam_id WHERE a.id = :id FOR UPDATE OF a
                """).param("id", id).query((rs, n) -> new State(id, rs.getObject("exam_id", UUID.class),
                        rs.getString("attempt_mode"), rs.getString("resolved_title"),
                        instant(rs, "started_at"), instant(rs, "deadline_at"), rs.getInt("current_section"),
                        instant(rs, "section_started_at"), instant(rs, "submitted_at"),
                        rs.getObject("score", Integer.class), rs.getString("token_hash"),
                        rs.getObject("user_id", UUID.class), rs.getObject("review_question_id", UUID.class),
                        instant(rs, "review_opened_at"))).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "응시 기록을 찾을 수 없습니다."));
        if (!Objects.equals(state.userId(), userId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "응시 기록을 찾을 수 없습니다.");
        }
        if (trustedHash != null && MessageDigest.isEqual(trustedHash.getBytes(StandardCharsets.US_ASCII),
                state.tokenHash().getBytes(StandardCharsets.US_ASCII))) return state;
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

    private String token() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }
}
