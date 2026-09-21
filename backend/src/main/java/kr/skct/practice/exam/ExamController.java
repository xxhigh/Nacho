package kr.skct.practice.exam;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class ExamController {
    private final ExamService exams;
    private final AttemptService attempts;

    public record Answer(@NotNull @Size(max = 20) List<@NotNull Integer> selected, boolean flagged) {}

    public ExamController(ExamService exams, AttemptService attempts) { this.exams = exams; this.attempts = attempts; }

    @GetMapping("/exams")
    public List<ExamService.Exam> list() { return exams.list(); }

    @PostMapping("/exams/{id}/attempts")
    @ResponseStatus(HttpStatus.CREATED)
    public AttemptService.Started start(@PathVariable UUID id) { return attempts.start(id); }

    @GetMapping("/attempts/{id}")
    public AttemptService.Attempt get(@PathVariable UUID id, @RequestHeader("X-Attempt-Token") String token) {
        return attempts.get(id, token);
    }

    @GetMapping("/attempts/{id}/status")
    public AttemptService.Status status(@PathVariable UUID id, @RequestHeader("X-Attempt-Token") String token) {
        return attempts.status(id, token);
    }

    @PutMapping("/attempts/{id}/answers/{questionId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void save(@PathVariable UUID id, @PathVariable UUID questionId, @RequestHeader("X-Attempt-Token") String token,
                     @Valid @RequestBody Answer answer) {
        attempts.save(id, token, questionId, answer.selected(), answer.flagged());
    }

    @PostMapping("/attempts/{id}/sections/{section}/complete")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void completeSection(@PathVariable UUID id, @PathVariable int section,
                                @RequestHeader("X-Attempt-Token") String token) {
        attempts.completeSection(id, token, section);
    }

    @PostMapping("/attempts/{id}/submit")
    public AttemptService.Result submit(@PathVariable UUID id, @RequestHeader("X-Attempt-Token") String token) {
        return attempts.submit(id, token);
    }

    @GetMapping("/attempts/{id}/result")
    public AttemptService.Result result(@PathVariable UUID id, @RequestHeader("X-Attempt-Token") String token) {
        return attempts.result(id, token);
    }
}
