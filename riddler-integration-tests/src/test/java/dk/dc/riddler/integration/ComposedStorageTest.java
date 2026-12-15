package dk.dc.riddler.integration;

import dk.dc.riddler.core.*;
import dk.dc.riddler.filesystem.FilesystemBlobStore;
import dk.dc.riddler.filesystem.FilesystemStorageOwnership;
import dk.dc.riddler.postgres.PostgresMetadataRepository;
import dk.dc.riddler.service.StorageCoordinator;
import dk.dc.riddler.testsupport.StorageContract;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
class ComposedStorageTest extends StorageContract {
    @Container
    final PostgreSQLContainer<?> database = new PostgreSQLContainer<>("postgres:17");
    @TempDir Path root;

    private PostgresMetadataRepository repository() {
        return new PostgresMetadataRepository(database.getJdbcUrl(), database.getUsername(), database.getPassword());
    }

    @Override
    protected FileStorage openStorage(long maxBytes) throws Exception {
        return coordinator(maxBytes);
    }

    private StorageCoordinator coordinator(long maxBytes) throws Exception {
        var ownership = FilesystemStorageOwnership.acquire(root);
        PostgresMetadataRepository metadata = null;
        FilesystemBlobStore blobs = null;
        try {
            metadata = repository();
            blobs = new FilesystemBlobStore(root, maxBytes);
            blobs.recoverStaging();
            return StorageCoordinator.recoverAndOpen(metadata, blobs, maxBytes, ownership);
        } catch (Exception | Error failure) {
            if (blobs != null) {
                try { blobs.close(); } catch (Exception cleanup) { failure.addSuppressed(cleanup); }
            }
            if (metadata != null) {
                try { metadata.close(); } catch (Exception cleanup) { failure.addSuppressed(cleanup); }
            }
            try { ownership.close(); } catch (Exception cleanup) { failure.addSuppressed(cleanup); }
            throw failure;
        }
    }

    private UploadIntent intent() {
        return new UploadIntent(UUID.randomUUID(), BlobId.random(), "test.bin",
                "application/octet-stream", Instant.now().truncatedTo(ChronoUnit.MICROS));
    }

    private Path physical(BlobId id) {
        return root.resolve(id.value() + ".blob");
    }

    @Test
    void restartReconcilesPendingOperationsAndPreservesPublishedContent() throws Exception {
        var pending = intent();
        var published = intent();
        var deleted = intent();
        try (var ownership = FilesystemStorageOwnership.acquire(root);
             var metadata = repository();
             var blobs = new FilesystemBlobStore(root, 3)) {
            metadata.beginUpload(pending);
            blobs.put(pending.blobId(), new ByteArrayInputStream(new byte[]{1}));
            metadata.beginUpload(published);
            metadata.publishUpload(published.fileId(),
                    blobs.put(published.blobId(), new ByteArrayInputStream(new byte[]{2})));
            metadata.beginUpload(deleted);
            metadata.publishUpload(deleted.fileId(),
                    blobs.put(deleted.blobId(), new ByteArrayInputStream(new byte[]{3})));
            metadata.beginDelete(deleted.fileId()).orElseThrow();
            Files.write(root.resolve(".staging-abandoned.tmp"), new byte[]{9});
        }
        try (var recovered = coordinator(3)) {
            assertEquals(1, recovered.list(10, 0).size());
            assertFalse(Files.exists(physical(pending.blobId())));
            assertFalse(Files.exists(physical(deleted.blobId())));
            assertFalse(Files.exists(root.resolve(".staging-abandoned.tmp")));
            assertTrue(Files.exists(physical(published.blobId())));
            try (var stream = recovered.open(published.fileId())) {
                assertArrayEquals(new byte[]{2}, stream.readAllBytes());
            }
        }
        try (var metadata = repository()) {
            assertTrue(metadata.pendingUploads().isEmpty());
            assertTrue(metadata.pendingCleanups().isEmpty());
        }
    }

    @Test
    void competingDeleteWaitsForOpenReaderAndOwnershipIsRetained() throws Exception {
        try (var storage = coordinator(3);
             var executor = Executors.newSingleThreadExecutor()) {
            var file = storage.save("test.bin", null, new ByteArrayInputStream(new byte[]{1, 2, 3}));
            BlobId blob;
            try (var metadata = repository()) {
                blob = metadata.find(file.id()).orElseThrow().blob().id();
            }
            try (var stream = storage.open(file.id())) {
                assertTrue(executor.submit(() -> storage.delete(file.id())).get(10, TimeUnit.SECONDS));
                assertTrue(storage.find(file.id()).isEmpty());
                assertTrue(Files.exists(physical(blob)));
                assertThrows(StoredFileNotFoundException.class, () -> storage.open(file.id()));
                assertThrows(java.io.IOException.class, storage::close);
                assertThrows(StorageException.class, () -> FilesystemStorageOwnership.acquire(root));
                assertArrayEquals(new byte[]{1, 2, 3}, stream.readAllBytes());
            }
            assertFalse(Files.exists(physical(blob)));
        }
        try (var next = coordinator(3)) {
            assertTrue(next.list(10, 0).isEmpty());
        }
    }
}
