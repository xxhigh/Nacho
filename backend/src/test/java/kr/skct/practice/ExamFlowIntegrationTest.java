package kr.skct.practice;

import static org.assertj.core.api.Assertions.*;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import kr.skct.practice.common.Json;
import kr.skct.practice.common.ApiException;
import kr.skct.practice.exam.AttemptService;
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
