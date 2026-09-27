package kr.skct.practice.storage;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.google.cloud.storage.BlobId;
import com.google.cloud.storage.BlobInfo;
import com.google.cloud.storage.Storage;
import com.google.cloud.storage.StorageException;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class GcsMediaStorageTest {
    private static final String KEY = "a".repeat(64) + ".png";

    @Test
    void storesAndReadsContentAddressedObjectUnderPrefix() throws Exception {
        Storage client = mock(Storage.class);
        var storage = new GcsMediaStorage(client, "nacho-media", "production/media/");
        byte[] content = {1, 2, 3};

        storage.put(KEY, content);

        var info = ArgumentCaptor.forClass(BlobInfo.class);
        verify(client).create(info.capture(), same(content), any(Storage.BlobTargetOption[].class));
        assertThat(info.getValue().getBlobId()).isEqualTo(BlobId.of("nacho-media", "production/media/" + KEY));
        assertThat(info.getValue().getContentType()).isEqualTo("image/png");

        when(client.readAllBytes(eq(info.getValue().getBlobId()), any(Storage.BlobSourceOption[].class)))
                .thenReturn(content);
        assertThat(storage.get(KEY).getContentAsByteArray()).containsExactly(content);
    }

    @Test
    void treatsExistingObjectAsSuccessAndRejectsInvalidKeys() throws Exception {
        Storage client = mock(Storage.class);
        var storage = new GcsMediaStorage(client, "nacho-media", "media");
        when(client.create(any(), any(byte[].class), any(Storage.BlobTargetOption[].class)))
                .thenThrow(new StorageException(412, "conditionNotMet"));

        assertThatCode(() -> storage.put(KEY, new byte[]{1})).doesNotThrowAnyException();
        assertThatThrownBy(() -> storage.get("../secret.png")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void distinguishesMissingObjectsFromStorageFailures() {
        Storage client = mock(Storage.class);
        var storage = new GcsMediaStorage(client, "nacho-media", "media");
        when(client.readAllBytes(any(BlobId.class), any(Storage.BlobSourceOption[].class)))
                .thenThrow(new StorageException(404, "notFound"));

        assertThatThrownBy(() -> storage.get(KEY)).isInstanceOf(MediaNotFoundException.class);
    }
}
