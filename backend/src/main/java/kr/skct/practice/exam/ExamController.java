package kr.skct.practice.exam;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import kr.skct.practice.auth.AuthUserRepository;
import kr.skct.practice.common.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class ExamController {
    private final ExamService exams;
    private final AttemptService attempts;
    private final PracticeService practice;
    private final AuthUserRepository users;
    private final boolean googleEnabled;

    public record ExamRequest(@NotNull String mode) {}
    public record Answer(@NotNull @Size(max = 20) List<@NotNull Integer> selected, boolean flagged) {}
    public record PracticeRequest(@NotNull String subjectKey, String typeKey,
                                  @jakarta.validation.constraints.Min(1) @jakarta.validation.constraints.Max(100) int count) {}

    public ExamController(ExamService exams, AttemptService attempts, PracticeService practice, AuthUserRepository users,
                          @Value("${app.auth.google.enabled:false}") boolean googleEnabled) {
        this.exams = exams;
        this.attempts = attempts;
        this.practice = practice;
        this.users = users;
        this.googleEnabled = googleEnabled;
    }

    private UUID owner(Authentication authentication) {
        if (!googleEnabled) return null;
        if (authentication == null || !(authentication.getPrincipal() instanceof OidcUser user)) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "로그인이 필요합니다.");
        }
        return users.findGoogle(user.getSubject())
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "사용자 정보를 찾지 못했습니다."))
                .id();
    }

    @GetMapping("/exams")
    public List<ExamService.Exam> list() { return exams.list(); }

    @GetMapping("/practice/catalog")
    public List<PracticeService.SubjectOption> practiceCatalog() { return practice.catalog(); }

    @PostMapping("/practice/attempts")
    @ResponseStatus(HttpStatus.CREATED)
    public AttemptService.Started startPractice(@Valid @RequestBody PracticeRequest request, Authentication authentication) {
        return attempts.startPractice(request.subjectKey(), request.typeKey(), request.count(), owner(authentication));
    }

    @PostMapping("/exams/{id}/attempts")
    @ResponseStatus(HttpStatus.CREATED)
    public AttemptService.Started start(@PathVariable UUID id,
                                        @Valid @RequestBody(required = false) ExamRequest request, Authentication authentication) {
        return attempts.start(id, owner(authentication), request == null ? "EXAM" : request.mode());
    }

    @GetMapping("/attempts/{id}")
    public AttemptService.Attempt get(@PathVariable UUID id, @RequestHeader("X-Attempt-Token") String token,
                                      Authentication authentication) {
        return attempts.get(id, token, owner(authentication));
    }

    @GetMapping("/attempts/{id}/status")
    public AttemptService.Status status(@PathVariable UUID id, @RequestHeader("X-Attempt-Token") String token,
                                        Authentication authentication) {
        return attempts.status(id, token, owner(authentication));
    }

    @PostMapping("/attempts/{id}/questions/{questionId}/start")
    public AttemptService.QuestionTiming startQuestion(@PathVariable UUID id, @PathVariable UUID questionId,
            @RequestHeader("X-Attempt-Token") String token, Authentication authentication) {
        return attempts.startQuestion(id, token, questionId, owner(authentication));
    }

    @PostMapping("/attempts/{id}/questions/{questionId}/complete")
    public AttemptService.QuestionTiming completeQuestion(@PathVariable UUID id, @PathVariable UUID questionId,
            @RequestHeader("X-Attempt-Token") String token, Authentication authentication) {
        return attempts.completeQuestion(id, token, questionId, owner(authentication));
    }

    @PostMapping("/attempts/{id}/questions/{questionId}/review/open")
    public AttemptService.QuestionReview openReview(@PathVariable UUID id, @PathVariable UUID questionId,
            @RequestHeader("X-Attempt-Token") String token, Authentication authentication) {
        return attempts.openReview(id, token, questionId, owner(authentication));
    }

    @PostMapping("/attempts/{id}/questions/{questionId}/review/close")
    public AttemptService.ReviewClosed closeReview(@PathVariable UUID id, @PathVariable UUID questionId,
            @RequestHeader("X-Attempt-Token") String token, Authentication authentication) {
        return attempts.closeReview(id, token, questionId, owner(authentication));
    }

    @PutMapping("/attempts/{id}/answers/{questionId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void save(@PathVariable UUID id, @PathVariable UUID questionId, @RequestHeader("X-Attempt-Token") String token,
                     @Valid @RequestBody Answer answer, Authentication authentication) {
        attempts.save(id, token, questionId, answer.selected(), answer.flagged(), owner(authentication));
    }

    @PostMapping("/attempts/{id}/sections/{section}/start")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void startSection(@PathVariable UUID id, @PathVariable int section,
                             @RequestHeader("X-Attempt-Token") String token, Authentication authentication) {
        attempts.startSection(id, token, section, owner(authentication));
    }

    @PostMapping("/attempts/{id}/sections/{section}/complete")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void completeSection(@PathVariable UUID id, @PathVariable int section,
                                @RequestHeader("X-Attempt-Token") String token, Authentication authentication) {
        attempts.completeSection(id, token, section, owner(authentication));
    }

    @PostMapping("/attempts/{id}/submit")
    public AttemptService.Result submit(@PathVariable UUID id, @RequestHeader("X-Attempt-Token") String token,
                                        Authentication authentication) {
        return attempts.submit(id, token, owner(authentication));
    }

    @GetMapping("/attempts/{id}/result")
    public AttemptService.Result result(@PathVariable UUID id, @RequestHeader("X-Attempt-Token") String token,
                                        Authentication authentication) {
        return attempts.result(id, token, owner(authentication));
    }
}
