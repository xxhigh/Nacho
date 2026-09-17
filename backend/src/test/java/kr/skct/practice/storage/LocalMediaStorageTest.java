package kr.skct.practice.storage;

import static org.assertj.core.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LocalMediaStorageTest {
    @TempDir Path directory;

    @Test
    void rejectsTraversalAndKeepsContentAddressedObjectsImmutable() throws Exception {
        var storage = new LocalMediaStorage(directory.toString());
        assertThatThrownBy(() -> storage.put("../outside.jpg", new byte[]{1})).isInstanceOf(IllegalArgumentException.class);
        String key = "a".repeat(64) + ".png";
        storage.put(key, new byte[]{1, 2, 3});
        storage.put(key, new byte[]{4});
        assertThat(storage.get(key).getContentAsByteArray()).containsExactly(1, 2, 3);
        try (var files = Files.list(directory)) { assertThat(files.count()).isEqualTo(1); }
    }

    @Test
    void rejectsHtmlEvenWhenTheClientCallsItAnImage() {
        assertThatThrownBy(() -> MediaService.detectExtension("<svg onload='alert(1)'/>".getBytes()))
                .hasMessageContaining("JPEG");
        assertThat(MediaService.detectExtension(new byte[]{(byte) 255, (byte) 216, (byte) 255})).isEqualTo("jpg");
    }
}
