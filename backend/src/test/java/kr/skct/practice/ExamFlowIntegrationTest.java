package kr.skct.practice;

import static org.assertj.core.api.Assertions.*;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kr.skct.practice.auth.AuthUserRepository;
import org.springframework.session.Session;
import org.springframework.session.SessionRepository;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import kr.skct.practice.common.Json;
import kr.skct.practice.common.ApiException;
import kr.skct.practice.exam.AttemptService;
import kr.skct.practice.exam.PracticeService;
import kr.skct.practice.exam.QuestionClassifier;
import kr.skct.practice.exam.QuestionTaxonomy;
import kr.skct.practice.exam.ReviewedQuestionClassifications;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

/** Run against a dedicated, disposable PostgreSQL database. No Docker dependency in the test runner. */
@EnabledIfEnvironmentVariable(named = "TEST_DATABASE_URL", matches = ".+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ExamFlowIntegrationTest {
    static final Path ROOT = temporary();
    @Autowired Environment environment;
    @Autowired JdbcClient jdbc;
    @Autowired AttemptService attemptService;
    @Autowired PracticeService practiceCatalog;
    @Autowired QuestionClassifier questionClassifier;
    @Autowired DataSource dataSource;
    @Autowired SessionRepository<?> loginSessions;
    @Autowired AuthUserRepository authUsers;
    final HttpClient http = HttpClient.newHttpClient();

    static Path temporary() {
        try { return Files.createTempDirectory("skct-integration-"); }
        catch (Exception e) { throw new IllegalStateException(e); }
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("TEST_DATABASE_URL"));
        registry.add("spring.datasource.username", () -> System.getenv().getOrDefault("TEST_DATABASE_USER", "skct"));
        registry.add("spring.datasource.password", () -> System.getenv().getOrDefault("TEST_DATABASE_PASSWORD", "skct-local-dev"));
        registry.add("app.source-directory", () -> ROOT.resolve("questions").toString());
        registry.add("app.storage.local-root", () -> ROOT.resolve("media").toString());
        registry.add("app.import-on-startup", () -> false);
        registry.add("app.admin-token", () -> "integration-admin");
    }

    @Test
    void sessionCookiePersistsForFiftyHoursAndLogoutInvalidatesIt() throws Exception {
        var initial = request("GET", "/api/auth/csrf", null, null, null);
        assertThat(initial.statusCode()).isEqualTo(200);
        String setCookie = initial.headers().firstValue("Set-Cookie").orElseThrow();
        assertThat(setCookie).startsWith("JSESSIONID=").contains("Max-Age=180000", "Expires=", "HttpOnly", "SameSite=Lax");
        String cookie = setCookie.split(";", 2)[0];
        String sessionId = new String(Base64.getDecoder().decode(cookie.substring("JSESSIONID=".length())), StandardCharsets.UTF_8);
        assertThat(jdbc.sql("SELECT max_inactive_interval FROM spring_session WHERE session_id = :id")
                .param("id", sessionId).query(Integer.class).single()).isEqualTo(180_000);

        String subject = UUID.randomUUID().toString();
        var user = authUsers.upsertGoogle(subject, subject + "@example.com", "쿠키 테스트", null, true);
        var principal = new DefaultOidcUser(List.of(new SimpleGrantedAuthority("ROLE_USER")),
                new OidcIdToken("test-token", Instant.now(), Instant.now().plusSeconds(3600), Map.of("sub", subject)));
        persistAuthentication(loginSessions, sessionId,
                new OAuth2AuthenticationToken(principal, principal.getAuthorities(), "google"));

        // A fresh HTTP client models reopening the browser with its persisted cookie.
        var reopened = HttpClient.newHttpClient().send(HttpRequest.newBuilder(
                        URI.create("http://localhost:" + environment.getProperty("local.server.port") + "/api/auth/csrf"))
                .header("Cookie", cookie).GET().build(), HttpResponse.BodyHandlers.ofString());
        assertThat(reopened.statusCode()).isEqualTo(200);
        assertThat(reopened.headers().allValues("Set-Cookie")).isEmpty();
        assertThat(jdbc.sql("SELECT count(*) FROM spring_session WHERE session_id = :id")
                .param("id", sessionId).query(Integer.class).single()).isEqualTo(1);

        var me = request("GET", "/api/auth/me", "Cookie", cookie, null);
        assertThat(me.statusCode()).isEqualTo(200);
        assertThat(Json.read(me.body()).path("id").asText()).isEqualTo(user.id().toString());

        var logout = request("POST", "/api/auth/logout", "Cookie", cookie, "");
        assertThat(logout.statusCode()).isEqualTo(204);
        assertThat(logout.headers().firstValue("Set-Cookie").orElseThrow()).startsWith("JSESSIONID=").contains("Max-Age=0");
        assertThat(jdbc.sql("SELECT count(*) FROM spring_session WHERE session_id = :id")
                .param("id", sessionId).query(Integer.class).single()).isZero();
        assertThat(request("GET", "/api/auth/me", "Cookie", cookie, null).statusCode()).isEqualTo(401);
    }

    @Test
    void importsIdempotentlyProtectsAnswersSnapshotsQuestionsAndGradesOnce() throws Exception {
        assertThat(jdbc.sql("SELECT to_regclass('public.spring_session') IS NOT NULL")
                .query(Boolean.class).single()).isTrue();
        assertThat(jdbc.sql("SELECT to_regclass('public.spring_session_attributes') IS NOT NULL")
                .query(Boolean.class).single()).isTrue();
        String sourceKey = "fixture-" + UUID.randomUUID();
        fixture(sourceKey, 1, "", 1);
        fixture(sourceKey, 2, "<img src='file:///missing.png'>", 2);
        fixture(sourceKey, 21, "", 1);
        assertThat(request("POST", "/api/admin/imports", "X-Admin-Token", "wrong", "").statusCode()).isEqualTo(403);
        assertThat(request("POST", "/api/admin/imports", "X-Admin-Token", "integration-admin", "").statusCode()).isEqualTo(200);
        assertThat(request("POST", "/api/admin/imports", "X-Admin-Token", "integration-admin", "").statusCode()).isEqualTo(200);
        UUID exam = jdbc.sql("SELECT id FROM exams WHERE source_key = :key").param("key", sourceKey).query(UUID.class).single();
        assertThat(jdbc.sql("SELECT count(*) FROM questions WHERE exam_id = :id").param("id", exam).query(Integer.class).single()).isEqualTo(3);
        assertThat(jdbc.sql("SELECT count(*) FROM questions WHERE exam_id = :id AND subject_key IS NOT NULL")
                .param("id", exam).query(Integer.class).single()).isEqualTo(3);
        var unclassifiedPractice = attemptService.startPractice("verbal-comprehension", "unclassified", 20, null);
        assertThat(attemptService.get(unclassifiedPractice.id(), unclassifiedPractice.token(), null).title())
                .isEqualTo("언어이해 · 미분류");
        var unclassified = json(request("GET", "/api/admin/classifications/unclassified?limit=20",
                "X-Admin-Token", "integration-admin", null));
        JsonNode classificationTarget = null;
        for (var candidate : unclassified.path("questions")) {
            if (candidate.path("sourceKey").asText().equals(sourceKey) && candidate.path("number").asInt() == 1) {
                classificationTarget = candidate;
                break;
            }
        }
        assertThat(classificationTarget).isNotNull();
        String classificationId = classificationTarget.path("id").asText();
        assertThat(request("PUT", "/api/admin/questions/" + classificationId + "/classification",
                "X-Admin-Token", "integration-admin", "{\"typeKey\":\"topic\"}").statusCode()).isEqualTo(204);
        assertThat(jdbc.sql("SELECT question_type_key FROM questions WHERE id = :id")
                .param("id", UUID.fromString(classificationId)).query(String.class).single()).isEqualTo("topic");
        assertThat(jdbc.sql("SELECT classification_source FROM questions WHERE id = :id")
                .param("id", UUID.fromString(classificationId)).query(String.class).single()).isEqualTo("MANUAL");
        var practice = attemptService.startPractice("verbal-comprehension", null, 20, null);
        var practiceAttempt = attemptService.get(practice.id(), practice.token(), null);
        assertThat(practiceAttempt.mode()).isEqualTo("PRACTICE");
        assertThat(practiceAttempt.questions()).isNotEmpty().hasSizeLessThanOrEqualTo(20);
        assertThat(practiceAttempt.questions()).allMatch(question -> question.sourceNumber() != null && question.sourceTitle() != null);
        assertThat(attemptService.submit(practice.id(), practice.token(), null).mode()).isEqualTo("PRACTICE");
        UUID firstUser = UUID.randomUUID(), secondUser = UUID.randomUUID();
        for (UUID userId : List.of(firstUser, secondUser)) {
            jdbc.sql("""
                    INSERT INTO users(id, provider, provider_subject, email, display_name)
                    VALUES (:id, 'google', :subject, :email, '테스트 사용자')
                    """).param("id", userId).param("subject", userId.toString())
                    .param("email", userId + "@example.com").update();
        }
        var owned = attemptService.start(exam, firstUser);
        assertThat(jdbc.sql("SELECT user_id FROM attempts WHERE id = :id").param("id", owned.id())
                .query(UUID.class).single()).isEqualTo(firstUser);
        assertThat(attemptService.status(owned.id(), owned.token(), firstUser).id()).isEqualTo(owned.id());
        assertThatThrownBy(() -> attemptService.status(owned.id(), owned.token(), secondUser))
                .isInstanceOfSatisfying(ApiException.class, error -> assertThat(error.status()).isEqualTo(HttpStatus.NOT_FOUND));
        assertThatThrownBy(() -> attemptService.submit(owned.id(), owned.token(), secondUser))
                .isInstanceOfSatisfying(ApiException.class, error -> assertThat(error.status()).isEqualTo(HttpStatus.NOT_FOUND));
        assertThatThrownBy(() -> attemptService.result(owned.id(), owned.token(), null))
                .isInstanceOfSatisfying(ApiException.class, error -> assertThat(error.status()).isEqualTo(HttpStatus.NOT_FOUND));
        JsonNode started = json(request("POST", "/api/exams/" + exam + "/attempts", null, null, ""));
        String id = started.path("id").asText(), token = started.path("token").asText();
        assertThat(request("GET", "/api/attempts/" + id, "X-Attempt-Token", "0".repeat(64), null).statusCode()).isEqualTo(403);
        assertThat(request("GET", "/api/attempts/" + id + "/result", "X-Attempt-Token", token, null).statusCode()).isEqualTo(409);
        var publicResponse = request("GET", "/api/attempts/" + id, "X-Attempt-Token", token, null);
        assertThat(publicResponse.body()).doesNotContain("\"answers\"", "explanation", "source_record", "onclick", "<script");
        var questions = json(publicResponse).path("questions");
        assertThat(questions.size()).isEqualTo(1);
        assertThat(json(publicResponse).path("currentSectionName").asText()).isEqualTo("언어이해");
        String questionId = questions.get(0).path("id").asText();
        assertThat(request("PUT", "/api/attempts/" + id + "/answers/" + questionId, "X-Attempt-Token", token,
                "{\"selected\":[99],\"flagged\":false}").statusCode()).isEqualTo(400);
        assertThat(request("PUT", "/api/attempts/" + id + "/answers/" + questionId, "X-Attempt-Token", token,
                "{\"selected\":[1],\"flagged\":true}").statusCode()).isEqualTo(204);
        var afterSave = json(request("GET", "/api/attempts/" + id, "X-Attempt-Token", token, null));
        assertThat(afterSave.path("questions").get(0).path("selected").get(0).asInt()).isEqualTo(1);
        assertThat(request("POST", "/api/attempts/" + id + "/sections/1/complete", "X-Attempt-Token", token, "").statusCode()).isEqualTo(204);
        var secondSection = json(request("GET", "/api/attempts/" + id, "X-Attempt-Token", token, null));
        assertThat(secondSection.path("currentSectionName").asText()).isEqualTo("자료해석");
        assertThat(secondSection.path("questions").get(0).path("number").asInt()).isEqualTo(21);
        assertThat(request("PUT", "/api/attempts/" + id + "/answers/" + questionId, "X-Attempt-Token", token,
                "{\"selected\":[2],\"flagged\":false}").statusCode()).isEqualTo(409);
        // Changing source answer while an attempt is running must not alter its grading.
        fixture(sourceKey, 1, "", 2);
        assertThat(request("POST", "/api/admin/imports", "X-Admin-Token", "integration-admin", "").statusCode()).isEqualTo(200);
        assertThat(jdbc.sql("SELECT question_type_key FROM questions WHERE id = :id")
                .param("id", UUID.fromString(classificationId)).query(String.class).single()).isEqualTo("topic");
        var result = json(request("POST", "/api/attempts/" + id + "/submit", "X-Attempt-Token", token, ""));
        assertThat(result.path("score").asInt()).isEqualTo(1);
        assertThat(result.path("submittedAt").isNull()).isFalse();
        assertThat(jdbc.sql("SELECT submitted_at IS NOT NULL FROM attempts WHERE id = :id")
                .param("id", UUID.fromString(id)).query(Boolean.class).single()).isTrue();
        assertThat(json(request("GET", "/api/attempts/" + id + "/status", "X-Attempt-Token", token, null))
                .path("submittedAt").isNull()).isFalse();
        assertThat(result.path("questions").get(0).path("answers").get(0).asInt()).isEqualTo(1);
        var repeated = json(request("POST", "/api/attempts/" + id + "/submit", "X-Attempt-Token", token, ""));
        assertThat(repeated).isEqualTo(result);
        assertThat(request("PUT", "/api/attempts/" + id + "/answers/" + questionId, "X-Attempt-Token", token,
                "{\"selected\":[2],\"flagged\":false}").statusCode()).isEqualTo(409);
        assertThat(request("GET", "/api/admin/issues", "X-Admin-Token", "integration-admin", null).body()).contains(sourceKey);
        var expired = json(request("POST", "/api/exams/" + exam + "/attempts", null, null, ""));
        UUID expiredId = UUID.fromString(expired.path("id").asText());
        jdbc.sql("""
                UPDATE attempts SET started_at = now() - interval '101 minutes',
                section_started_at = now() - interval '101 minutes', deadline_at = now() - interval '1 minute'
                WHERE id = :id
                """)
                .param("id", expiredId).update();
        var expiryResult = json(request("GET", "/api/attempts/" + expiredId + "/result", "X-Attempt-Token", expired.path("token").asText(), null));
        assertThat(expiryResult.path("score").asInt()).isZero();
        assertThat(expiryResult.path("submittedAt").isNull()).isFalse();
    }

    @Test
    void examPracticeWaitsForEverySectionAndStartsTimersIdempotently() throws Exception {
        String sourceKey = "section-practice-" + UUID.randomUUID();
        for (int number : List.of(1, 21, 41, 61, 81)) fixture(sourceKey, number, "", 1);
        json(request("POST", "/api/admin/imports", "X-Admin-Token", "integration-admin", ""));
        UUID exam = jdbc.sql("SELECT id FROM exams WHERE source_key = :key").param("key", sourceKey).query(UUID.class).single();
        assertThat(request("POST", "/api/exams/" + exam + "/attempts", null, null,
                "{\"mode\":\"INVALID\"}").statusCode()).isEqualTo(400);
        var started = json(request("POST", "/api/exams/" + exam + "/attempts", null, null,
                "{\"mode\":\"EXAM_PRACTICE\"}"));
        UUID id = UUID.fromString(started.path("id").asText());
        String token = started.path("token").asText();
        // Waiting for longer than the original full exam duration must not advance a section.
        jdbc.sql("UPDATE attempts SET started_at = now() - interval '2 hours', deadline_at = now() - interval '1 hour' WHERE id = :id")
                .param("id", id).update();
        var waiting = attemptService.get(id, token, null);
        assertThat(waiting.mode()).isEqualTo("EXAM_PRACTICE");
        assertThat(waiting.currentSection()).isEqualTo(1);
        assertThat(waiting.sectionStartedAt()).isNull();
        assertThat(waiting.sectionDeadlineAt()).isNull();
        assertThat(waiting.questions()).isEmpty();
        assertThat(attemptService.status(id, token, null).submittedAt()).isNull();
        UUID firstQuestion = jdbc.sql("SELECT question_id FROM attempt_questions WHERE attempt_id = :id AND question_number = 1")
                .param("id", id).query(UUID.class).single();
        assertThat(request("PUT", "/api/attempts/" + id + "/answers/" + firstQuestion, "X-Attempt-Token", token,
                "{\"selected\":[1],\"flagged\":false}").statusCode()).isEqualTo(409);
        assertThat(request("POST", "/api/attempts/" + id + "/sections/1/complete", "X-Attempt-Token", token, "").statusCode()).isEqualTo(409);
        assertThat(request("POST", "/api/attempts/" + id + "/sections/2/start", "X-Attempt-Token", token, "").statusCode()).isEqualTo(409);
        for (int section = 1; section <= 5; section++) {
            assertThat(attemptService.get(id, token, null).sectionStartedAt()).isNull();
            assertThat(request("POST", "/api/attempts/" + id + "/sections/" + section + "/start", "X-Attempt-Token", token, "").statusCode()).isEqualTo(204);
            var active = attemptService.get(id, token, null);
            assertThat(active.currentSection()).isEqualTo(section);
            assertThat(active.questions()).hasSize(1);
            assertThat(Duration.between(active.sectionStartedAt(), active.sectionDeadlineAt())).isEqualTo(Duration.ofMinutes(15));
            attemptService.startSection(id, token, section, null);
            assertThat(attemptService.get(id, token, null).sectionStartedAt()).isEqualTo(active.sectionStartedAt());
            attemptService.save(id, token, active.questions().getFirst().id(), List.of(1), false, null);
            if (section == 1) {
                attemptService.completeSection(id, token, section, null);
                attemptService.completeSection(id, token, section, null);
            } else {
                // An expired active section stops at the next waiting section, even after a long absence.
                jdbc.sql("UPDATE attempts SET section_started_at = now() - interval '100 minutes' WHERE id = :id")
                        .param("id", id).update();
            }
            var next = attemptService.get(id, token, null);
            if (section < 5) {
                assertThat(next.currentSection()).isEqualTo(section + 1);
                assertThat(next.sectionStartedAt()).isNull();
                assertThat(next.questions()).isEmpty();
                assertThat(next.submittedAt()).isNull();
            } else {
                assertThat(next.submittedAt()).isNotNull();
                assertThat(attemptService.result(id, token, null).score()).isEqualTo(5);
            }
        }
        assertThat(request("POST", "/api/attempts/" + id + "/sections/5/start", "X-Attempt-Token", token, "").statusCode()).isEqualTo(409);
    }

    @Test
    void recordsQuestionTimesAndSharesOnlyTheOwnersFastestOriginalQuestionTime() throws Exception {
        String sourceKey = "question-times-" + UUID.randomUUID();
        fixture(sourceKey, 1, "", 1);
        fixture(sourceKey, 21, "", 1);
        json(request("POST", "/api/admin/imports", "X-Admin-Token", "integration-admin", ""));
        UUID exam = jdbc.sql("SELECT id FROM exams WHERE source_key = :key").param("key", sourceKey).query(UUID.class).single();
        UUID user = timingUser(), otherUser = timingUser();
        var first = attemptService.start(exam, user);
        var original = attemptService.get(first.id(), first.token(), user).questions().getFirst();
        assertThat(original.fastestElapsedMillis()).isNull();
        assertThat(original.elapsedMillis()).isNull();
        assertThatThrownBy(() -> attemptService.completeQuestion(first.id(), first.token(), original.id(), user))
                .isInstanceOf(ApiException.class);
        var opened = attemptService.startQuestion(first.id(), first.token(), original.id(), user);
        assertThat(attemptService.startQuestion(first.id(), first.token(), original.id(), user).openedAt()).isEqualTo(opened.openedAt());
        assertThat(attemptService.get(first.id(), first.token(), user).questions().getFirst().openedAt()).isEqualTo(opened.openedAt());
        assertThatThrownBy(() -> attemptService.completeQuestion(first.id(), first.token(), original.id(), user))
                .isInstanceOf(ApiException.class);
        attemptService.save(first.id(), first.token(), original.id(), List.of(1), false, user);
        jdbc.sql("UPDATE attempt_questions SET opened_at = now() - interval '40 seconds' WHERE attempt_id = :id AND question_id = :question")
                .param("id", first.id()).param("question", original.id()).update();
        var completed = attemptService.completeQuestion(first.id(), first.token(), original.id(), user);
        assertThat(completed.elapsedMillis()).isBetween(40_000L, 45_000L);
        assertThat(attemptService.completeQuestion(first.id(), first.token(), original.id(), user)).extracting(
                AttemptService.QuestionTiming::completedAt, AttemptService.QuestionTiming::elapsedMillis)
                .containsExactly(completed.completedAt(), completed.elapsedMillis());
        // Give the simulated historical solve an exact duration for minimum comparisons.
        jdbc.sql("UPDATE attempt_questions SET opened_at = completed_at - interval '40 seconds', elapsed_millis = 40000 WHERE attempt_id = :id AND question_id = :question")
                .param("id", first.id()).param("question", original.id()).update();
        assertThat(attemptService.get(first.id(), first.token(), user).questions().getFirst().fastestElapsedMillis()).isNull();
        attemptService.completeSection(first.id(), first.token(), 1, user);
        var legacy = attemptService.get(first.id(), first.token(), user).questions().getFirst();
        assertThatThrownBy(() -> attemptService.startQuestion(first.id(), first.token(), original.id(), user))
                .isInstanceOf(ApiException.class);
        attemptService.save(first.id(), first.token(), legacy.id(), List.of(1), false, user);
        var result = attemptService.submit(first.id(), first.token(), user);
        assertThat(result.questions().getFirst().elapsedMillis()).isEqualTo(40_000);
        assertThat(result.questions().getLast().elapsedMillis()).isNull();

        var foreign = attemptService.start(exam, otherUser);
        attemptService.startQuestion(foreign.id(), foreign.token(), original.id(), otherUser);
        attemptService.save(foreign.id(), foreign.token(), original.id(), List.of(1), false, otherUser);
        attemptService.completeQuestion(foreign.id(), foreign.token(), original.id(), otherUser);
        jdbc.sql("UPDATE attempt_questions SET opened_at = completed_at - interval '5 seconds', elapsed_millis = 5000 WHERE attempt_id = :id AND question_id = :question")
                .param("id", foreign.id()).param("question", original.id()).update();
        var repeated = attemptService.start(exam, user);
        assertThat(attemptService.get(repeated.id(), repeated.token(), user).questions().getFirst().fastestElapsedMillis()).isEqualTo(40_000);
        assertThatThrownBy(() -> attemptService.startQuestion(repeated.id(), repeated.token(), original.id(), otherUser))
                .isInstanceOfSatisfying(ApiException.class, error -> assertThat(error.status()).isEqualTo(HttpStatus.NOT_FOUND));
        attemptService.startQuestion(repeated.id(), repeated.token(), original.id(), user);
        attemptService.save(repeated.id(), repeated.token(), original.id(), List.of(2), false, user);
        jdbc.sql("UPDATE attempt_questions SET opened_at = now() - interval '20 seconds' WHERE attempt_id = :id AND question_id = :question")
                .param("id", repeated.id()).param("question", original.id()).update();
        var submitted = attemptService.submit(repeated.id(), repeated.token(), user);
        assertThat(submitted.questions().getFirst().elapsedMillis()).isBetween(20_000L, 25_000L);
        var practice = attemptService.startPractice("verbal-comprehension", null, 100, user);
        var sameOriginal = attemptService.get(practice.id(), practice.token(), user).questions().stream()
                .filter(question -> question.id().equals(original.id())).findFirst().orElseThrow();
        assertThat(sameOriginal.fastestElapsedMillis()).isEqualTo(submitted.questions().getFirst().elapsedMillis());
        // Unanswered questions never acquire a completed solve or contribute to a minimum.
        attemptService.startQuestion(practice.id(), practice.token(), original.id(), user);
        attemptService.submit(practice.id(), practice.token(), user);
        assertThat(attemptService.result(practice.id(), practice.token(), user).questions().stream()
                .filter(question -> question.id().equals(original.id())).findFirst().orElseThrow().elapsedMillis()).isNull();

        var expired = attemptService.start(exam, user);
        attemptService.startQuestion(expired.id(), expired.token(), original.id(), user);
        attemptService.save(expired.id(), expired.token(), original.id(), List.of(1), false, user);
        Instant sectionStart = Instant.now().minusSeconds(901);
        jdbc.sql("UPDATE attempts SET started_at = :start, section_started_at = :section WHERE id = :id")
                .param("start", java.sql.Timestamp.from(sectionStart.minusSeconds(100)))
                .param("section", java.sql.Timestamp.from(sectionStart)).param("id", expired.id()).update();
        jdbc.sql("UPDATE attempt_questions SET opened_at = :opened WHERE attempt_id = :id AND question_id = :question")
                .param("opened", java.sql.Timestamp.from(sectionStart.plusSeconds(860)))
                .param("id", expired.id()).param("question", original.id()).update();
        assertThat(attemptService.get(expired.id(), expired.token(), user).currentSection()).isEqualTo(2);
        assertThat(jdbc.sql("SELECT elapsed_millis FROM attempt_questions WHERE attempt_id = :id AND question_id = :question")
                .param("id", expired.id()).param("question", original.id()).query(Long.class).single()).isEqualTo(40_000);
    }

    @Test
    void practiceAnswerReviewPausesQuestionAndSectionTimersUntilClosed() throws Exception {
        String sourceKey = "answer-review-" + UUID.randomUUID();
        fixture(sourceKey, 1, "", 2);
        json(request("POST", "/api/admin/imports", "X-Admin-Token", "integration-admin", ""));
        UUID exam = jdbc.sql("SELECT id FROM exams WHERE source_key = :key").param("key", sourceKey).query(UUID.class).single();

        var real = attemptService.start(exam, null);
        UUID question = attemptService.get(real.id(), real.token(), null).questions().getFirst().id();
        assertThat(request("POST", "/api/attempts/" + real.id() + "/questions/" + question + "/review/open",
                "X-Attempt-Token", real.token(), "").statusCode()).isEqualTo(403);

        var practice = attemptService.start(exam, null, "EXAM_PRACTICE");
        UUID id = practice.id();
        String token = practice.token(), review = "/api/attempts/" + id + "/questions/" + question + "/review/";
        attemptService.startSection(id, token, 1, null);
        attemptService.startQuestion(id, token, question, null);
        jdbc.sql("UPDATE attempts SET started_at = now() - interval '2 hours', section_started_at = now() - interval '14 minutes' WHERE id = :id")
                .param("id", id).update();
        jdbc.sql("UPDATE attempt_questions SET opened_at = now() - interval '40 seconds' WHERE attempt_id = :id").param("id", id).update();
        var opened = json(request("POST", review + "open", "X-Attempt-Token", token, ""));
        assertThat(opened.path("answers").get(0).asInt()).isEqualTo(2);
        assertThat(opened.path("explanation").path("html").asText()).contains("해설 원문입니다.");

        // Ten minutes pass while the review stays open; without the pause the section would have expired.
        rewind(id, "10 minutes");
        var paused = attemptService.get(id, token, null);
        assertThat(paused.currentSection()).isEqualTo(1);
        assertThat(paused.sectionStartedAt()).isNotNull();
        assertThat(paused.reviewQuestionId()).isEqualTo(question);
        var reopened = json(request("POST", review + "open", "X-Attempt-Token", token, ""));
        assertThat(Instant.parse(reopened.path("reviewOpenedAt").asText())).isEqualTo(paused.reviewOpenedAt());

        var closed = json(request("POST", review + "close", "X-Attempt-Token", token, ""));
        assertThat(closed.path("pausedMillis").asLong()).isBetween(600_000L, 605_000L);
        assertThat(Duration.between(Instant.now(), Instant.parse(closed.path("sectionDeadlineAt").asText())))
                .isBetween(Duration.ofSeconds(50), Duration.ofSeconds(60));
        var resumed = attemptService.get(id, token, null);
        assertThat(resumed.reviewQuestionId()).isNull();
        assertThat(resumed.questions().getFirst().pausedMillis()).isEqualTo(closed.path("pausedMillis").asLong());

        // Answering without closing first still ends the pause and keeps the viewing time out of the record.
        json(request("POST", review + "open", "X-Attempt-Token", token, ""));
        rewind(id, "1 minute");
        attemptService.save(id, token, question, List.of(2), false, null);
        assertThat(attemptService.get(id, token, null).reviewQuestionId()).isNull();
        assertThat(attemptService.completeQuestion(id, token, question, null).elapsedMillis()).isBetween(40_000L, 45_000L);
    }

    /** Simulates time passing for an attempt whose answer review is open. */
    private void rewind(UUID id, String interval) {
        jdbc.sql("UPDATE attempts SET section_started_at = section_started_at - CAST(:interval AS interval), "
                + "review_opened_at = review_opened_at - CAST(:interval AS interval) WHERE id = :id")
                .param("interval", interval).param("id", id).update();
        jdbc.sql("UPDATE attempt_questions SET opened_at = opened_at - CAST(:interval AS interval) WHERE attempt_id = :id")
                .param("interval", interval).param("id", id).update();
    }

    @Test
    void mergesLegacyTypesAndAssignsReviewedArithmeticWithoutOverwritingManualAssignments() throws Exception {
        String sourceKey = "2026_상_2";
        fixture(sourceKey, 42, "", 1);
        fixture(sourceKey, 43, "경우의 수", 1);
        fixture(sourceKey, 44, "확률", 1);
        fixture(sourceKey, 49, "", 1);
        json(request("POST", "/api/admin/imports", "X-Admin-Token", "integration-admin", ""));
        UUID exam = jdbc.sql("SELECT id FROM exams WHERE source_key = :key").param("key", sourceKey).query(UUID.class).single();
        jdbc.sql("UPDATE questions SET question_type_key = 'counting', classification_source = 'MANUAL' WHERE exam_id = :exam AND question_number = 43")
                .param("exam", exam).update();
        jdbc.sql("UPDATE questions SET question_type_key = 'probability', public_content = jsonb_set(public_content, '{question,text}', to_jsonb('확률'::text)) WHERE exam_id = :exam AND question_number = 44")
                .param("exam", exam).update();
        jdbc.sql("UPDATE questions SET question_type_key = 'cost-profit', classification_source = 'MANUAL' WHERE exam_id = :exam AND question_number = 49")
                .param("exam", exam).update();
        var historical = attemptService.startPractice("creative-math", null, 100, null);
        jdbc.sql("UPDATE attempts SET practice_type_key = 'counting' WHERE id = :id").param("id", historical.id()).update();
        var originalSnapshots = attemptService.get(historical.id(), historical.token(), null).questions();

        new ResourceDatabasePopulator(new ClassPathResource("db/migration/V11__creative_math_types_and_reviewed_arithmetic.sql"))
                .execute(dataSource);
        questionClassifier.run(null);
        assertThat(jdbc.sql("SELECT question_type_key FROM questions WHERE exam_id = :exam ORDER BY question_number")
                .param("exam", exam).query(String.class).list()).containsExactly("arithmetic", "counting-probability", "counting-probability", "cost-profit");
        assertThat(jdbc.sql("SELECT classification_source FROM questions WHERE exam_id = :exam AND question_number = 42")
                .param("exam", exam).query(String.class).single()).isEqualTo("MANUAL");
        assertThat(jdbc.sql("SELECT practice_type_key FROM attempts WHERE id = :id").param("id", historical.id()).query(String.class).single())
                .isEqualTo("counting-probability");
        assertThat(attemptService.get(historical.id(), historical.token(), null).questions()).isEqualTo(originalSnapshots);
        var catalog = practiceCatalog.catalog().stream().filter(subject -> subject.key().equals("creative-math")).findFirst().orElseThrow();
        assertThat(catalog.types()).filteredOn(type -> type.key().equals("counting-probability"))
                .extracting(PracticeService.TypeOption::count).containsExactly(2);
        assertThat(catalog.types()).filteredOn(type -> type.key().equals("arithmetic"))
                .extracting(PracticeService.TypeOption::count).containsExactly(1);
        assertThat(catalog.types()).extracting(PracticeService.TypeOption::key).doesNotContain("counting", "probability");
        var mergedPractice = attemptService.startPractice("creative-math", "probability", 20, null);
        assertThat(attemptService.get(mergedPractice.id(), mergedPractice.token(), null).questions()).hasSize(2);
        var arithmeticPractice = attemptService.startPractice("creative-math", "arithmetic", 20, null);
        assertThat(attemptService.get(arithmeticPractice.id(), arithmeticPractice.token(), null).questions()).hasSize(1);
    }

    @Test
    void reclassifiesReviewedReasoningIncludingManualTypesAndPreservesPracticeSnapshots() throws Exception {
        String[][] reviewed = {
                {"2026_상_2", "61", "ordering"}, {"2026_상_2", "62", "proposition"},
                {"2026_상_2", "63", "table"}, {"2026_상_2", "65", "truth-game"},
                {"2026_상_2", "69", "seating"}, {"2024_하_1", "75", "ox-filling"},
                {"2024_하_2", "71", "information-organization"}
        };
        for (var row : reviewed) fixture(row[0], Integer.parseInt(row[1]), "", 1);
        json(request("POST", "/api/admin/imports", "X-Admin-Token", "integration-admin", ""));
        for (var row : reviewed) {
            jdbc.sql("""
                    UPDATE questions q SET question_type_key = 'grouping', classification_source = 'MANUAL'
                    FROM exams e WHERE q.exam_id = e.id AND e.source_key = :key AND q.question_number = :number
                    """).param("key", row[0]).param("number", Integer.parseInt(row[1])).update();
        }
        var historical = attemptService.startPractice("verbal-reasoning", null, 100, null);
        jdbc.sql("UPDATE attempts SET practice_type_key = 'grouping' WHERE id = :id").param("id", historical.id()).update();
        var snapshots = attemptService.get(historical.id(), historical.token(), null).questions();
        new ResourceDatabasePopulator(new ClassPathResource("db/migration/V12__review_all_verbal_reasoning_types.sql"))
                .execute(dataSource);
        questionClassifier.run(null);
        // Reimport must preserve each reviewed manual assignment, even for empty statements.
        json(request("POST", "/api/admin/imports", "X-Admin-Token", "integration-admin", ""));
        for (var row : reviewed) {
            assertThat(jdbc.sql("""
                    SELECT q.question_type_key || ':' || q.classification_source FROM questions q JOIN exams e ON e.id = q.exam_id
                    WHERE e.source_key = :key AND q.question_number = :number
                    """).param("key", row[0]).param("number", Integer.parseInt(row[1])).query(String.class).single())
                    .isEqualTo(row[2] + ":MANUAL");
            var practice = attemptService.startPractice("verbal-reasoning", row[2], 100, null);
            assertThat(attemptService.get(practice.id(), practice.token(), null).questions()).isNotEmpty();
        }
        assertThat(jdbc.sql("SELECT practice_type_key FROM attempts WHERE id = :id").param("id", historical.id())
                .query(String.class).single()).isEqualTo("table");
        assertThat(attemptService.get(historical.id(), historical.token(), null).questions()).isEqualTo(snapshots);
        var catalog = practiceCatalog.catalog().stream().filter(subject -> subject.key().equals("verbal-reasoning")).findFirst().orElseThrow();
        assertThat(catalog.types()).extracting(PracticeService.TypeOption::key)
                .contains("proposition", "ordering", "table", "ox-filling", "seating", "information-organization", "truth-game")
                .doesNotContain("bundling", "grouping", "connecting", "matching");
    }

    @Test
    @org.springframework.transaction.annotation.Transactional
    void authoritativeMigrationReviewsAll1100QuestionsAndPreservesHistoricalSnapshots() {
        List<String> sources = List.of("2024_하_1", "2024_하_2", "2024_하_3", "2025_상_1", "2025_상_2", "2025_상_3",
                "2025_하_1", "2025_하_2", "2025_하_3", "2026_상_1", "2026_상_2");
        for (String source : sources) {
            jdbc.sql("INSERT INTO exams(id, source_key, title, duration_minutes) VALUES (:id, :key, :key, 75) ON CONFLICT (source_key) DO NOTHING")
                    .param("id", UUID.randomUUID()).param("key", source).update();
            UUID exam = jdbc.sql("SELECT id FROM exams WHERE source_key = :key").param("key", source).query(UUID.class).single();
            for (int number = 1; number <= 100; number++) {
                jdbc.sql("""
                        INSERT INTO questions(id, exam_id, question_number, public_content, answers, review_content, source_record,
                                              ready, issues, subject_key, question_type_key, classification_source)
                        VALUES (:id, :exam, :number, '{}', '[1]', '{}', '{}', true, '[]', :subject, 'obsolete', 'MANUAL')
                        ON CONFLICT (exam_id, question_number) DO UPDATE SET ready = true,
                            question_type_key = 'obsolete', classification_source = 'MANUAL'
                        """).param("id", UUID.randomUUID()).param("exam", exam).param("number", number)
                        .param("subject", QuestionTaxonomy.subject(number).key()).update();
            }
        }
        String originals = jdbc.sql("SELECT md5(string_agg(public_content::text || answers::text || review_content::text, '' ORDER BY id)) FROM questions")
                .query(String.class).single();
        var historical = attemptService.startPractice("verbal-comprehension", null, 1, null);
        jdbc.sql("UPDATE attempts SET practice_type_key = 'title' WHERE id = :id").param("id", historical.id()).update();
        String snapshots = jdbc.sql("SELECT row_to_json(q)::text FROM attempt_questions q WHERE attempt_id = :id")
                .param("id", historical.id()).query(String.class).single();
        new ResourceDatabasePopulator(new ClassPathResource("db/migration/V13__authoritative_problem_classification_review.sql"))
                .execute(dataSource);
        questionClassifier.run(null);
        int unknown = 0;
        for (String source : sources) {
            var types = jdbc.sql("""
                    SELECT q.question_type_key, q.classification_source FROM questions q JOIN exams e ON q.exam_id = e.id
                    WHERE e.source_key = :key ORDER BY question_number
                    """).param("key", source).query((rs, n) -> new String[]{rs.getString(1), rs.getString(2)}).list();
            assertThat(types).hasSize(100);
            for (int number = 1; number <= 100; number++) {
                var review = ReviewedQuestionClassifications.find(source, number);
                assertThat(types.get(number - 1)[0]).as(source + "/" + number).isEqualTo(review.typeKey());
                assertThat(types.get(number - 1)[1]).isEqualTo("MANUAL");
                if (review.typeKey() == null) unknown++;
            }
        }
        assertThat(unknown).isEqualTo(11);
        assertThat(jdbc.sql("SELECT md5(string_agg(public_content::text || answers::text || review_content::text, '' ORDER BY id)) FROM questions")
                .query(String.class).single()).isEqualTo(originals);
        assertThat(jdbc.sql("SELECT row_to_json(q)::text FROM attempt_questions q WHERE attempt_id = :id")
                .param("id", historical.id()).query(String.class).single()).isEqualTo(snapshots);
        assertThat(jdbc.sql("SELECT practice_type_key FROM attempts WHERE id = :id").param("id", historical.id())
                .query(String.class).single()).isEqualTo("topic");
        for (String type : List.of("arithmetic-geometric", "various-sequences", "special-sequence", "unclassified")) {
            assertThat(attemptService.startPractice("sequence-reasoning", type, 20, null).id()).isNotNull();
        }
        var sequence = practiceCatalog.catalog().stream().filter(subject -> subject.key().equals("sequence-reasoning")).findFirst().orElseThrow();
        assertThat(sequence.types()).extracting(PracticeService.TypeOption::key)
                .containsExactly("arithmetic-geometric", "various-sequences", "special-sequence", "unclassified");
    }

    private <S extends Session> void persistAuthentication(SessionRepository<S> repository, String id, Authentication authentication) {
        S session = repository.findById(id);
        assertThat(session).isNotNull();
        session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,
                new SecurityContextImpl(authentication));
        repository.save(session);
    }

    private UUID timingUser() {
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO users(id, provider, provider_subject, email, display_name) VALUES (:id, 'google', :subject, :email, '시간 기록 테스트')")
                .param("id", id).param("subject", id.toString()).param("email", id + "@example.com").update();
        return id;
    }

    private void fixture(String key, int number, String extra, int answer) throws Exception {
        Path folder = ROOT.resolve("questions").resolve(key).resolve(Integer.toString(number));
        Files.createDirectories(folder);
        Files.writeString(folder.resolve("source.json"), """
                {"schema_version":2,"question_number":%d,"complete":true,"metadata_complete":true,
                 "question":{"html":"<p onclick='bad()'>테스트 문제</p><script>bad()</script>%s"},
                 "choices":[{"number":1,"html":"첫 번째"},{"number":2,"html":"두 번째"}],"answer":%d,
                 "explanation":{"html":"<p>해설 원문입니다.</p>"}}
                """.formatted(number, extra, answer));
    }

    private HttpResponse<String> request(String method, String path, String header, String token, String body) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + environment.getProperty("local.server.port") + path))
                .timeout(Duration.ofSeconds(30)).header("Content-Type", "application/json");
        if (header != null) builder.header(header, token);
        builder.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private JsonNode json(HttpResponse<String> response) {
        assertThat(response.statusCode()).withFailMessage(response.body()).isBetween(200, 299);
        return Json.read(response.body());
    }
}
