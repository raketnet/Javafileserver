package dk.dc.riddler.integration;

import dk.dc.riddler.core.StorageException;
import dk.dc.riddler.core.UploadIntent;
import dk.dc.riddler.core.BlobId;
import dk.dc.riddler.filesystem.FilesystemStorageNamespace;
import dk.dc.riddler.filesystem.FilesystemStorageOwnership;
import dk.dc.riddler.postgres.PostgresMetadataRepository;
import dk.dc.riddler.postgres.PostgresStorageNamespace;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
class StorageNamespaceTest {
    @Container
    final PostgreSQLContainer<?> database = new PostgreSQLContainer<>("postgres:17");
    @TempDir Path temp;

    private PostgresStorageNamespace binding() {
        return new PostgresStorageNamespace(database.getJdbcUrl(), database.getUsername(), database.getPassword());
    }

    private PostgresMetadataRepository repository() {
        return new PostgresMetadataRepository(database.getJdbcUrl(), database.getUsername(), database.getPassword());
    }

    @Test void matchingBindingSurvivesReopenAndRejectsOtherRoot() throws Exception {
        Path first = Files.createDirectory(temp.resolve("first"));
        Path second = Files.createDirectory(temp.resolve("second"));
        UUID id = UUID.randomUUID();
        try (var repo = repository(); var owner = FilesystemStorageOwnership.acquire(first)) {
            assertThrows(StorageException.class, () -> binding().verify(id));
            FilesystemStorageNamespace.initialize(first, id);
            binding().initialize(id);
        }
        try (var owner = FilesystemStorageOwnership.acquire(first)) {
            assertEquals(id, FilesystemStorageNamespace.read(first));
            binding().verify(FilesystemStorageNamespace.read(first));
            assertThrows(StorageException.class, () -> FilesystemStorageNamespace.initialize(first, UUID.randomUUID()));
            assertThrows(StorageException.class, () -> binding().initialize(UUID.randomUUID()));
        }
        try (var owner = FilesystemStorageOwnership.acquire(second)) {
            assertThrows(java.io.IOException.class, () -> FilesystemStorageNamespace.read(second));
            FilesystemStorageNamespace.initialize(second, UUID.randomUUID());
            assertThrows(StorageException.class, () -> binding().verify(FilesystemStorageNamespace.read(second)));
        }
    }

    @Test void provisioningRejectsExistingDataAndMalformedMarker() throws Exception {
        Path root = Files.createDirectory(temp.resolve("root"));
        try (var repo = repository(); var owner = FilesystemStorageOwnership.acquire(root)) {
            repo.beginUpload(new UploadIntent(UUID.randomUUID(), BlobId.random(), "existing",
                    "text/plain", Instant.now()));
            assertThrows(StorageException.class, () -> binding().initialize(UUID.randomUUID()));
            Files.writeString(root.resolve("existing.blob"), "data");
            assertThrows(StorageException.class, () -> FilesystemStorageNamespace.initialize(root, UUID.randomUUID()));
            Files.writeString(root.resolve(".riddler-namespace"), "invalid");
            assertThrows(StorageException.class, () -> FilesystemStorageNamespace.read(root));
        }
    }
}
