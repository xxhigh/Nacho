package kr.skct.practice.storage;

import java.io.IOException;
import java.time.Duration;
import java.util.UUID;
import kr.skct.practice.common.ApiException;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class MediaController {
    private final MediaService media;
    private final MediaStorage storage;

    public MediaController(MediaService media, MediaStorage storage) {
        this.media = media;
        this.storage = storage;
    }

    @GetMapping("/api/media/{id}")
    public ResponseEntity<Resource> get(@PathVariable UUID id) {
        var record = media.find(id);
        try {
            return ResponseEntity.ok().contentType(MediaType.parseMediaType(record.contentType()))
                    .contentLength(record.byteSize()).cacheControl(CacheControl.maxAge(Duration.ofDays(30)).cachePrivate())
                    .header("X-Content-Type-Options", "nosniff").body(storage.get(record.storageKey()));
        } catch (MediaNotFoundException exception) {
            throw new ApiException(HttpStatus.NOT_FOUND, "이미지 파일을 찾을 수 없습니다.");
        } catch (IOException exception) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "이미지 저장소에 연결할 수 없습니다.");
        }
    }
}
