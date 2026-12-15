package dk.dc.riddler.postgres;

import dk.dc.riddler.core.*;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
class PostgresMetadataRepositoryTest {
    @Container
    final PostgreSQLContainer<?> database = new PostgreSQLContainer<>("postgres:17");

    private PostgresMetadataRepository repository() {
        return new PostgresMetadataRepository(database.getJdbcUrl(), database.getUsername(), database.getPassword());
    }

    private UploadIntent intent() {
        return new UploadIntent(UUID.randomUUID(), BlobId.random(), "test.bin",
                "application/octet-stream", Instant.now().truncatedTo(ChronoUnit.MICROS));
    }

    private BlobDescriptor descriptor(UploadIntent intent) {
        return new BlobDescriptor(intent.blobId(), 42, "a".repeat(64));
    }

    @Test
    void journalSurvivesRestartAndPublicationIsAtomic() throws Exception {
        var intent = intent();
        try (var repo = repository()) {
            repo.beginUpload(intent);
            assertTrue(repo.find(intent.fileId()).isEmpty());
            assertTrue(repo.list(10, 0).isEmpty());
            assertEquals(intent, repo.pendingUpload(intent.fileId()).orElseThrow());
            assertThrows(StorageException.class, () -> repo.beginUpload(intent));
            assertThrows(StorageException.class, () -> repo.beginUpload(new UploadIntent(
                    UUID.randomUUID(), intent.blobId(), "other", "text/plain", intent.createdAt())));
        }
        try (var repo = repository()) {
            assertEquals(1, repo.pendingUploads().size());
            assertThrows(StorageException.class, () -> repo.publishUpload(intent.fileId(),
                    new BlobDescriptor(BlobId.random(), 42, "a".repeat(64))));
            assertTrue(repo.beginDelete(intent.fileId()).isEmpty());
            assertEquals(intent.metadata(descriptor(intent)), repo.publishUpload(intent.fileId(), descriptor(intent)));
            assertTrue(repo.pendingUploads().isEmpty());
            assertEquals(intent.metadata(descriptor(intent)), repo.find(intent.fileId()).orElseThrow());
            assertTrue(repo.abandonUpload(intent.fileId()).isEmpty());
        }
    }

    @Test
    void deleteHidesMetadataAndCleanupSurvivesRestart() throws Exception {
        var intent = intent();
        CleanupIntent cleanup;
        try (var repo = repository()) {
            repo.beginUpload(intent);
            repo.publishUpload(intent.fileId(), descriptor(intent));
            cleanup = repo.beginDelete(intent.fileId()).orElseThrow();
            assertEquals(cleanup, repo.beginDelete(intent.fileId()).orElseThrow());
            assertTrue(repo.find(intent.fileId()).isEmpty());
            assertTrue(repo.list(10, 0).isEmpty());
        }
        try (var repo = repository()) {
            assertEquals(cleanup, repo.pendingCleanup(intent.fileId()).orElseThrow());
            assertEquals(1, repo.pendingCleanups().size());
            assertThrows(StorageException.class, () -> repo.completeCleanup(
                    new CleanupIntent(intent.fileId(), BlobId.random())));
            repo.completeCleanup(cleanup);
            repo.completeCleanup(cleanup);
            assertTrue(repo.pendingCleanups().isEmpty());
            assertTrue(repo.beginDelete(intent.fileId()).isEmpty());
        }
    }

    @Test
    void abandonedUploadIsNeverPublished() throws Exception {
        var intent = intent();
        try (var repo = repository()) {
            repo.beginUpload(intent);
            var cleanup = repo.abandonUpload(intent.fileId()).orElseThrow();
            assertEquals(intent.blobId(), cleanup.blobId());
            assertTrue(repo.pendingUploads().isEmpty());
            assertThrows(StorageException.class, () -> repo.publishUpload(intent.fileId(), descriptor(intent)));
            assertTrue(repo.find(intent.fileId()).isEmpty());
            assertThrows(UnsupportedOperationException.class, () -> repo.remove(intent.fileId()));
            repo.completeCleanup(cleanup);
        }
    }
}
