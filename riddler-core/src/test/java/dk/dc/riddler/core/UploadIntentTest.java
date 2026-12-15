package dk.dc.riddler.core;

import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class UploadIntentTest {
    @Test void derivesMetadataFromReservedIdentity() {
        var intent = new UploadIntent(UUID.randomUUID(), BlobId.random(),
                "folder/example.bin", "application/octet-stream", Instant.now());
        var descriptor = new BlobDescriptor(intent.blobId(), 42, "a".repeat(64));
        var metadata = intent.metadata(descriptor);
        assertEquals(intent.fileId(), metadata.id());
        assertEquals("example.bin", metadata.name());
        assertEquals(intent.createdAt(), metadata.createdAt());
        assertEquals(descriptor, metadata.blob());
    }

    @Test void rejectsUnrelatedBlobAndInvalidIdentities() {
        var intent = new UploadIntent(UUID.randomUUID(), BlobId.random(),
                "example.bin", "application/octet-stream", Instant.now());
        assertThrows(IllegalArgumentException.class, () ->
                intent.metadata(new BlobDescriptor(BlobId.random(), 0, "a".repeat(64))));
        assertThrows(NullPointerException.class, () -> new CleanupIntent(intent.fileId(), null));
    }
}
