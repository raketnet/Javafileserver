package dk.dc.riddler.filesystem;

import dk.dc.riddler.core.UploadTooLargeException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

class UploadLimitTest {
    @TempDir Path root;

    @Test void rejectsOversizeWithoutPublishingOrLeavingTemporaryFiles() throws Exception {
        var storage = new FilesystemStorage(root, 3);
        assertThrows(UploadTooLargeException.class,
                () -> storage.save("test.bin", null, new ByteArrayInputStream(new byte[4])));
        assertTrue(storage.list(10, 0).isEmpty());
        try (var files = Files.list(root)) {
            assertEquals(0, files.count());
        }
        assertEquals(3, storage.save("test.bin", null, new ByteArrayInputStream(new byte[3])).size());
    }
}
