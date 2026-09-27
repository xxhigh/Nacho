package kr.skct.practice.storage;

import com.google.cloud.storage.BlobId;
import com.google.cloud.storage.BlobInfo;
import com.google.cloud.storage.Storage;
import com.google.cloud.storage.StorageException;
import com.google.cloud.storage.StorageOptions;
import java.io.IOException;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Component
@ConditionalOnProperty(name = "app.storage.type", havingValue = "gcs")
public class GcsMediaStorage implements MediaStorage {
    private static final String KEY_PATTERN = "[a-f0-9]{64}\\.(jpg|png|gif|webp)";

    private final Storage storage;
    private final String bucket;
    private final String prefix;

    @Autowired
    public GcsMediaStorage(
            @Value("${app.storage.gcs.project-id:}") String projectId,
            @Value("${app.storage.gcs.bucket:}") String bucket,
            @Value("${app.storage.gcs.object-prefix:media}") String prefix) {
        this(createClient(projectId), bucket, prefix);
    }

    GcsMediaStorage(Storage storage, String bucket, String prefix) {
        if (!StringUtils.hasText(bucket)) {
            throw new IllegalArgumentException("GCS_BUCKET must be set when STORAGE_TYPE=gcs");
        }
        this.storage = storage;
        this.bucket = bucket.trim();
        this.prefix = normalizePrefix(prefix);
    }

    private static Storage createClient(String projectId) {
        var builder = StorageOptions.newBuilder();
        if (StringUtils.hasText(projectId)) builder.setProjectId(projectId.trim());
        return builder.build().getService();
    }

    private static String normalizePrefix(String value) {
        if (!StringUtils.hasText(value)) return "";
        String normalized = value.trim().replaceAll("^/+|/+$", "");
        if (normalized.isBlank() || normalized.contains("//")) {
            throw new IllegalArgumentException("Invalid GCS object prefix");
        }
        for (String segment : normalized.split("/")) {
            if (segment.equals(".") || segment.equals("..")) {
                throw new IllegalArgumentException("Invalid GCS object prefix");
            }
        }
        return normalized;
    }

    private BlobId blobId(String key) {
        if (!key.matches(KEY_PATTERN)) throw new IllegalArgumentException("Invalid storage key");
        return BlobId.of(bucket, prefix.isEmpty() ? key : prefix + "/" + key);
    }

    @Override
    public void put(String key, byte[] bytes) throws IOException {
        BlobId id = blobId(key);
        String extension = key.substring(key.lastIndexOf('.') + 1);
        String contentType = "image/" + (extension.equals("jpg") ? "jpeg" : extension.toLowerCase(Locale.ROOT));
        BlobInfo info = BlobInfo.newBuilder(id).setContentType(contentType).build();
        try {
            storage.create(info, bytes, Storage.BlobTargetOption.doesNotExist());
        } catch (StorageException exception) {
            if (exception.getCode() == 412) return;
            throw new IOException("Cloud Storage upload failed", exception);
        }
    }

    @Override
    public Resource get(String key) throws IOException {
        try {
            return new ByteArrayResource(storage.readAllBytes(blobId(key)));
        } catch (StorageException exception) {
            if (exception.getCode() == 404) {
                throw new MediaNotFoundException("Media object is missing");
            }
            throw new IOException("Cloud Storage download failed", exception);
        }
    }
}
