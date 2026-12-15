package dk.dc.riddler.integration;

import dk.dc.riddler.composed.ComposedStorageProvider;
import dk.dc.riddler.core.StorageException;
import dk.dc.riddler.spi.StorageConfiguration;
import dk.dc.riddler.spi.StorageRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
class ComposedProviderTest {
    @Container
    final PostgreSQLContainer<?> database = new PostgreSQLContainer<>("postgres:17");
    @TempDir Path temp;

    private StorageConfiguration config(Path root, boolean acknowledged) {
        return new StorageConfiguration(Map.of(
                "STORAGE_PATH", root.toString(), "DB_URL", database.getJdbcUrl(),
                "DB_USER", database.getUsername(), "DB_PASSWORD", database.getPassword(),
                "MAX_UPLOAD_BYTES", "3", "COMPOSED_SINGLE_HOST", Boolean.toString(acknowledged)));
    }

    @Test void explicitProvisioningDiscoveryAndRoundTrip() throws Exception {
        Path root = temp.resolve("data");
        var provider = StorageRegistry.discover(getClass().getClassLoader()).require("composed");
        assertThrows(IllegalArgumentException.class, () -> provider.open(config(root, false)));
        assertThrows(IOException.class, () -> provider.open(config(root, true)));
        ComposedStorageProvider.initialize(config(root, true));
        UUID id;
        try (var storage = provider.open(config(root, true))) {
            id = storage.save("sample", "text/plain", new ByteArrayInputStream(new byte[]{1, 2, 3})).id();
            assertThrows(StorageException.class, () -> provider.open(config(root, true)));
        }
        try (var storage = provider.open(config(root, true))) {
            try (var input = storage.open(id)) {
                assertArrayEquals(new byte[]{1, 2, 3}, input.readAllBytes());
            }
            assertTrue(storage.delete(id));
        }
    }

    @Test void wrongRootIsRejectedBeforeStagingRecovery() throws Exception {
        Path root = temp.resolve("correct");
        ComposedStorageProvider.initialize(config(root, true));
        Path wrong = Files.createDirectory(temp.resolve("wrong"));
        Files.writeString(wrong.resolve(".riddler-namespace"), UUID.randomUUID().toString());
        Path staging = Files.writeString(wrong.resolve(".staging-test.tmp"), "preserve");
        var provider = new ComposedStorageProvider();
        assertThrows(StorageException.class, () -> provider.open(config(wrong, true)));
        assertTrue(Files.exists(staging));
        try (var storage = provider.open(config(root, true))) {
            assertTrue(storage.list(10, 0).isEmpty());
        }
    }
}
