package kr.skct.practice.storage;

import java.io.IOException;
import org.springframework.core.io.Resource;

/** Storage port shared by the local filesystem and Google Cloud Storage adapters. */
public interface MediaStorage {
    void put(String key, byte[] bytes) throws IOException;
    Resource get(String key) throws IOException;
}

final class MediaNotFoundException extends IOException {
    MediaNotFoundException(String message) {
        super(message);
    }
}
