package kr.skct.practice.admin;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import kr.skct.practice.common.ApiException;
import kr.skct.practice.common.Json;
import kr.skct.practice.importer.QuestionImporter;
import kr.skct.practice.storage.MediaService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/admin")
public class AdminController {
    private final String token;
    private final QuestionImporter importer;
    private final MediaService media;
    private final JdbcClient jdbc;
    private final AdminClassificationService classifications;

    public record ClassificationRequest(@NotBlank String typeKey) {}

    public AdminController(@Value("${app.admin-token}") String token, QuestionImporter importer, MediaService media,
                           JdbcClient jdbc, AdminClassificationService classifications) {
        this.token = token; this.importer = importer; this.media = media; this.jdbc = jdbc;
        this.classifications = classifications;
    }

    private void authorize(String supplied) {
        if (token.isBlank()) throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "관리자 기능이 비활성화되어 있습니다. ADMIN_TOKEN을 설정해주세요.");
        if (!MessageDigest.isEqual(token.getBytes(StandardCharsets.UTF_8), supplied.getBytes(StandardCharsets.UTF_8))) {
            throw new ApiException(HttpStatus.FORBIDDEN, "관리자 키를 확인해주세요.");
        }
    }

    @PostMapping("/imports")
    public QuestionImporter.Report importAll(@RequestHeader("X-Admin-Token") String supplied) throws IOException {
        authorize(supplied);
        return importer.importAll();
    }

    @GetMapping("/issues")
    public List<Map<String, Object>> issues(@RequestHeader("X-Admin-Token") String supplied) {
        authorize(supplied);
        return jdbc.sql("""
                SELECT e.title, e.source_key, q.question_number, q.issues FROM questions q JOIN exams e ON q.exam_id = e.id
                WHERE NOT q.ready ORDER BY e.source_key DESC, q.question_number
                """).query((rs, n) -> Map.<String, Object>of("title", rs.getString("title"), "sourceKey", rs.getString("source_key"),
                        "number", rs.getInt("question_number"), "issues", Json.read(rs.getString("issues")))).list();
    }

    @GetMapping("/classifications/unclassified")
    public AdminClassificationService.Page unclassified(@RequestHeader("X-Admin-Token") String supplied,
            @RequestParam(defaultValue = "") String subject, @RequestParam(defaultValue = "20") int limit) {
        authorize(supplied);
        return classifications.unclassified(subject, limit);
    }

    @PutMapping("/questions/{id}/classification")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void classify(@RequestHeader("X-Admin-Token") String supplied, @PathVariable UUID id,
                         @Valid @RequestBody ClassificationRequest request) {
        authorize(supplied);
        classifications.classify(id, request.typeKey());
    }

    @PostMapping(value = "/media", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> upload(@RequestHeader("X-Admin-Token") String supplied, @RequestPart("file") MultipartFile file) throws IOException {
        authorize(supplied);
        var stored = media.store(file.getBytes());
        return Map.of("id", stored.id(), "url", stored.url(), "contentType", stored.contentType(), "byteSize", stored.byteSize());
    }
}
