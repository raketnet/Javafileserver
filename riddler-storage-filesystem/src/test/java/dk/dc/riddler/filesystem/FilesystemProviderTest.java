package dk.dc.riddler.filesystem;

import dk.dc.riddler.spi.StorageRegistry;
import dk.dc.riddler.spi.StorageConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class FilesystemProviderTest {
    @TempDir Path root;

    @Test void discoversAndOpensProvider() throws Exception {
        var registry = StorageRegistry.discover(getClass().getClassLoader());
        try (var storage = registry.require("filesystem").open(
                new StorageConfiguration(Map.of("STORAGE_PATH", root.toString())))) {
            assertTrue(storage.list(10, 0).isEmpty());
        }
    }
}
