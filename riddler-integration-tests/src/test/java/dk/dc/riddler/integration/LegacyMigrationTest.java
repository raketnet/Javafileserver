package dk.dc.riddler.integration;

import dk.dc.riddler.composed.ComposedStorageProvider;
import dk.dc.riddler.core.*;
import dk.dc.riddler.filesystem.FilesystemStorage;
import dk.dc.riddler.service.LegacyMigration;
import dk.dc.riddler.service.StorageCoordinator;
import dk.dc.riddler.spi.StorageConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
class LegacyMigrationTest {
    @Container
    final PostgreSQLContainer<?> database = new PostgreSQLContainer<>("postgres:17");
    @TempDir Path temp;

    private StorageConfiguration provision() throws Exception {
        var config = new StorageConfiguration(Map.of(
                "STORAGE_PATH", temp.resolve("destination").toString(),
                "DB_URL", database.getJdbcUrl(), "DB_USER", database.getUsername(),
                "DB_PASSWORD", database.getPassword(), "COMPOSED_SINGLE_HOST", "true",
                "MAX_UPLOAD_BYTES", "10"));
        ComposedStorageProvider.initialize(config);
        return config;
    }

    @Test void copiesAndResumesWithoutChangingSource() throws Exception {
        var config = provision();
        try (var source = new FilesystemStorage(temp.resolve("source"), 10)) {
            var first = source.save("first", "text/plain", new ByteArrayInputStream(new byte[]{1, 2}));
            var second = source.save("second", "text/plain", new ByteArrayInputStream(new byte[]{3}));
            try (var target = (StorageCoordinator) new ComposedStorageProvider().open(config)) {
                assertEquals(2, LegacyMigration.copy(source, target, 1));
                assertEquals(2, LegacyMigration.copy(source, target, 1));
                assertEquals(2, target.list(10, 0).size());
                for (var original : java.util.List.of(first, second)) {
                    var copy = target.find(original.id()).orElseThrow();
                    assertEquals(new FileRecord(original.id(), original.name(), original.contentType(),
                            original.size(), original.checksum(), original.createdAt().truncatedTo(ChronoUnit.MICROS)), copy);
                    try (var before = source.open(original.id()); var after = target.open(original.id())) {
                        assertArrayEquals(before.readAllBytes(), after.readAllBytes());
                    }
                }
            }
            assertEquals(2, source.list(10, 0).size());
        }
    }

    @Test void retryDetectsChangedSourceEvenWhenDestinationMatchesMetadata() throws Exception {
        var config = provision();
        Path root = temp.resolve("source");
        try (var source = new FilesystemStorage(root, 10);
             var target = (StorageCoordinator) new ComposedStorageProvider().open(config)) {
            var original = source.save("first", "text/plain", new ByteArrayInputStream(new byte[]{1}));
            assertEquals(1, LegacyMigration.copy(source, target, 1));
            Files.write(root.resolve(original.id() + ".bin"), new byte[]{9});
            assertThrows(StorageException.class, () -> LegacyMigration.copy(source, target, 1));
            try (var input = target.open(original.id())) {
                assertArrayEquals(new byte[]{1}, input.readAllBytes());
            }
        }
    }

    @Test void corruptSourceNeverPublishes() throws Exception {
        var config = provision();
        Path root = temp.resolve("source");
        try (var source = new FilesystemStorage(root, 10);
             var target = (StorageCoordinator) new ComposedStorageProvider().open(config)) {
            var original = source.save("first", "text/plain", new ByteArrayInputStream(new byte[]{1}));
            Files.write(root.resolve(original.id() + ".bin"), new byte[]{9});
            assertThrows(StorageException.class, () -> LegacyMigration.copy(source, target, 1));
            assertTrue(target.find(original.id()).isEmpty());
            assertArrayEquals(new byte[]{9}, Files.readAllBytes(root.resolve(original.id() + ".bin")));
        }
    }
}
