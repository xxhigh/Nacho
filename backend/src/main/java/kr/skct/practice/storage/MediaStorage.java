package kr.skct.practice.storage;

import java.io.IOException;
import org.springframework.core.io.Resource;

/** Implement this port for Google Cloud Storage without changing importers or media URLs. */
public interface MediaStorage {
    void put(String key, byte[] bytes) throws IOException;
    Resource get(String key) throws IOException;
}
