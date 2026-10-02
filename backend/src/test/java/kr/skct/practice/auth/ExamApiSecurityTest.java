package kr.skct.practice.auth;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.anyString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import kr.skct.practice.exam.AttemptService;
import kr.skct.practice.exam.ExamController;
import kr.skct.practice.exam.ExamService;
import kr.skct.practice.exam.PracticeService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.mock.web.MockHttpSession;
import com.jayway.jsonpath.JsonPath;

@WebMvcTest({ExamController.class, AuthController.class})
@Import(SecurityConfig.class)
@TestPropertySource(properties = {
        "app.auth.google.enabled=true",
        "app.auth.google.client-id=test-client",
        "app.auth.google.client-secret=test-secret",
        "app.auth.google.redirect-uri=http://localhost/login/oauth2/code/google"
})
class ExamApiSecurityTest {
    private static final UUID USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000100");
    @Autowired MockMvc mvc;
    @MockitoBean ExamService exams;
    @MockitoBean AttemptService attempts;
    @MockitoBean PracticeService practice;
    @MockitoBean GoogleOidcUserService oidcUsers;
    @MockitoBean AuthUserRepository users;

    @BeforeEach
    void userExists() {
        when(users.findGoogle(anyString())).thenReturn(Optional.of(
                new AuthUserRepository.User(USER_ID, "learner@example.com", "학습자", null)));
    }

    @Test
    void rejectsAnonymousExamAndAttemptRequests() throws Exception {
        UUID id = UUID.randomUUID();
        mvc.perform(get("/api/exams")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/exams/{id}/attempts", id).with(csrf())).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/attempts/{id}", id)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/attempts/{id}/status", id)).andExpect(status().isUnauthorized());
        mvc.perform(put("/api/attempts/{id}/answers/{questionId}", id, UUID.randomUUID()).with(csrf()))
                .andExpect(status().isUnauthorized());
        for (String action : List.of("start", "complete")) {
            mvc.perform(post("/api/attempts/{id}/questions/{question}/" + action, id, UUID.randomUUID()).with(csrf()))
                    .andExpect(status().isUnauthorized());
        }
        mvc.perform(post("/api/attempts/{id}/sections/1/start", id).with(csrf()))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/attempts/{id}/sections/1/complete", id).with(csrf()))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/attempts/{id}/submit", id).with(csrf())).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/attempts/{id}/result", id).header("X-Attempt-Token", "existing-token"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/media/{id}", id)).andExpect(status().isUnauthorized());
    }

    @Test
    void allowsGoogleSessionToListExams() throws Exception {
        when(exams.list()).thenReturn(List.of());
        mvc.perform(get("/api/exams").with(oidcLogin()))
                .andExpect(status().isOk());
        verify(exams).list();
    }

    @Test
    void requiresCsrfForMutationsAndAcceptsTokenFromEndpoint() throws Exception {
        UUID examId = UUID.randomUUID();
        mvc.perform(get("/api/auth/csrf")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/exams/{id}/attempts", examId).with(oidcLogin()))
                .andExpect(status().isForbidden());

        MvcResult tokenResponse = mvc.perform(get("/api/auth/csrf").with(oidcLogin()))
                .andExpect(status().isOk()).andReturn();
        String token = JsonPath.read(tokenResponse.getResponse().getContentAsString(), "$.token");
        MockHttpSession session = (MockHttpSession) tokenResponse.getRequest().getSession(false);
        mvc.perform(post("/api/exams/{id}/attempts", examId).session(session).with(oidcLogin())
                        .header("X-CSRF-TOKEN", token))
                .andExpect(status().isCreated());
        verify(attempts).start(examId, USER_ID, "EXAM");
        UUID attemptId = UUID.randomUUID();
        mvc.perform(post("/api/attempts/{id}/sections/1/start", attemptId).with(oidcLogin())
                        .header("X-Attempt-Token", "test-token"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/attempts/{id}/sections/1/start", attemptId).session(session).with(oidcLogin())
                        .header("X-CSRF-TOKEN", token).header("X-Attempt-Token", "test-token"))
                .andExpect(status().isNoContent());
        verify(attempts).startSection(attemptId, "test-token", 1, USER_ID);
        UUID questionId = UUID.randomUUID();
        for (String action : List.of("start", "complete")) {
            mvc.perform(post("/api/attempts/{id}/questions/{question}/" + action, attemptId, questionId).with(oidcLogin())
                            .header("X-Attempt-Token", "test-token"))
                    .andExpect(status().isForbidden());
            mvc.perform(post("/api/attempts/{id}/questions/{question}/" + action, attemptId, questionId).session(session).with(oidcLogin())
                            .header("X-CSRF-TOKEN", token).header("X-Attempt-Token", "test-token"))
                    .andExpect(status().isOk());
        }
        verify(attempts).startQuestion(attemptId, "test-token", questionId, USER_ID);
        verify(attempts).completeQuestion(attemptId, "test-token", questionId, USER_ID);
        mvc.perform(post("/api/auth/logout").session(session).with(oidcLogin())
                        .header("X-CSRF-TOKEN", token))
                .andExpect(status().isNoContent());
    }
}
