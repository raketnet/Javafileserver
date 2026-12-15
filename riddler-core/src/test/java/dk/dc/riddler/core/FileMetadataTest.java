package dk.dc.riddler.core;

import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class FileMetadataTest {
    private static final String CHECKSUM = "a".repeat(64);

    @Test void mapsToExistingPublicContract() {
        UUID fileId = UUID.randomUUID();
        var blob = new BlobDescriptor(BlobId.random(), 3, CHECKSUM);
        var created = Instant.now();
        var metadata = new FileMetadata(fileId, "folder/test.bin", "application/octet-stream", blob, created);
        assertEquals(new FileRecord(fileId, "test.bin", "application/octet-stream", 3, CHECKSUM, created),
                metadata.toFileRecord());
    }

    @Test void rejectsInvalidBlobDescriptors() {
        assertThrows(IllegalArgumentException.class, () -> new BlobDescriptor(BlobId.random(), -1, CHECKSUM));
        assertThrows(IllegalArgumentException.class, () -> new BlobDescriptor(BlobId.random(), 0, "invalid"));
        assertThrows(NullPointerException.class, () -> new BlobId(null));
    }
}
