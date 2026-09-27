package kr.skct.practice.storage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "app.storage.type", havingValue = "local", matchIfMissing = true)
public class LocalMediaStorage implements MediaStorage {
    private final Path root;

    public LocalMediaStorage(@Value("${app.storage.local-root}") String root) throws IOException {
        this.root = Path.of(root).toAbsolutePath().normalize();
        Files.createDirectories(this.root);
    }

    private Path resolve(String key) {
        if (!key.matches("[a-f0-9]{64}\\.(jpg|png|gif|webp)")) {
            throw new IllegalArgumentException("Invalid storage key");
        }
        return root.resolve(key);
    }

    @Override
    public void put(String key, byte[] bytes) throws IOException {
        Path destination = resolve(key);
        if (Files.exists(destination)) return;
        Path temporary = Files.createTempFile(root, "upload-", ".part");
        try {
            Files.write(temporary, bytes);
            Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    @Override
    public Resource get(String key) throws IOException {
        Path path = resolve(key);
        if (!Files.isRegularFile(path)) throw new MediaNotFoundException("Media file is missing");
        return new FileSystemResource(path);
    }
}
