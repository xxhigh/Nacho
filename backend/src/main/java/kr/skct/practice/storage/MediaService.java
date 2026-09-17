package kr.skct.practice.storage;

import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;
import kr.skct.practice.common.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

@Service
public class MediaService {
    public static final int MAX_BYTES = 10 * 1024 * 1024;
    private final JdbcClient jdbc;
    private final MediaStorage storage;

    public record Media(UUID id, String storageKey, String contentType, long byteSize) {
        public String url() { return "/api/media/" + id; }
    }

    public MediaService(JdbcClient jdbc, MediaStorage storage) {
        this.jdbc = jdbc;
        this.storage = storage;
    }

    public Media store(byte[] bytes) throws IOException {
        if (bytes.length == 0 || bytes.length > MAX_BYTES) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "이미지는 1바이트 이상, 10MB 이하여야 합니다.");
        }
        String extension = detectExtension(bytes);
        String key;
        try {
            key = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)) + "." + extension;
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
        storage.put(key, bytes);
        String type = "image/" + (extension.equals("jpg") ? "jpeg" : extension);
        jdbc.sql("""
                INSERT INTO media(id, storage_key, content_type, byte_size) VALUES (:id, :key, :type, :size)
                ON CONFLICT (storage_key) DO NOTHING
                """).param("id", UUID.randomUUID()).param("key", key).param("type", type)
                .param("size", bytes.length).update();
        return jdbc.sql("SELECT * FROM media WHERE storage_key = :key").param("key", key)
                .query(Media.class).single();
    }

    public Media find(UUID id) {
        return jdbc.sql("SELECT * FROM media WHERE id = :id").param("id", id).query(Media.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "이미지를 찾을 수 없습니다."));
    }

    static String detectExtension(byte[] bytes) {
        if (bytes.length >= 3 && (bytes[0] & 255) == 255 && (bytes[1] & 255) == 216 && (bytes[2] & 255) == 255) return "jpg";
        if (bytes.length >= 8 && HexFormat.of().formatHex(bytes, 0, 8).equals("89504e470d0a1a0a")) return "png";
        if (bytes.length >= 6 && (new String(bytes, 0, 6, java.nio.charset.StandardCharsets.US_ASCII).matches("GIF8[79]a"))) return "gif";
        if (bytes.length >= 12 && new String(bytes, 0, 4, java.nio.charset.StandardCharsets.US_ASCII).equals("RIFF")
                && new String(bytes, 8, 4, java.nio.charset.StandardCharsets.US_ASCII).equals("WEBP")) return "webp";
        throw new ApiException(HttpStatus.BAD_REQUEST, "JPEG, PNG, GIF, WebP 이미지만 지원합니다.");
    }
}

