package dk.dc.riddler.service;

import dk.dc.riddler.core.*;
import org.junit.jupiter.api.Test;

import java.io.*;
import java.time.Instant;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class StorageCoordinatorTest {
    private static final String CHECKSUM = "a".repeat(64);

    private static final class Journal implements TransactionalMetadataRepository {
        final Map<UUID, UploadIntent> uploads = new HashMap<>();
        final Map<UUID, FileMetadata> files = new HashMap<>();
        final Map<UUID, CleanupIntent> cleanups = new HashMap<>();
        boolean failBeforePublish;
        boolean failAfterPublish;
        boolean failAfterReserve;
        boolean failCleanupAck;

        public void beginUpload(UploadIntent intent) throws IOException {
            uploads.put(intent.fileId(), intent);
            if (failAfterReserve) throw new IOException("reservation response lost");
        }
        public FileMetadata publishUpload(UUID id, BlobDescriptor descriptor) throws IOException {
            if (failBeforePublish) throw new IOException("publication failed");
            var result = uploads.get(id).metadata(descriptor);
            files.put(id, result);
            uploads.remove(id);
            if (failAfterPublish) throw new IOException("publication response lost");
            return result;
        }
        public Optional<CleanupIntent> abandonUpload(UUID id) {
            var intent = uploads.remove(id);
            return intent == null ? Optional.empty() : enqueue(id, intent.blobId());
        }
        private Optional<CleanupIntent> enqueue(UUID id, BlobId blob) {
            var intent = new CleanupIntent(id, blob);
            cleanups.put(id, intent);
            return Optional.of(intent);
        }
        public Optional<CleanupIntent> beginDelete(UUID id) {
            var existing = cleanups.get(id);
            if (existing != null) return Optional.of(existing);
            var file = files.remove(id);
            return file == null ? Optional.empty() : enqueue(id, file.blob().id());
        }
        public void completeCleanup(CleanupIntent intent) throws IOException {
            if (failCleanupAck) throw new IOException("ack failed");
            cleanups.remove(intent.fileId(), intent);
        }
        public Optional<FileMetadata> find(UUID id) { return Optional.ofNullable(files.get(id)); }
        public List<FileMetadata> list(int limit, int offset) {
            return files.values().stream().skip(offset).limit(limit).toList();
        }
        public Optional<UploadIntent> pendingUpload(UUID id) { return Optional.ofNullable(uploads.get(id)); }
        public Optional<CleanupIntent> pendingCleanup(UUID id) { return Optional.ofNullable(cleanups.get(id)); }
        public List<UploadIntent> pendingUploads() { return List.copyOf(uploads.values()); }
        public List<CleanupIntent> pendingCleanups() { return List.copyOf(cleanups.values()); }
    }

    private static final class Blobs implements BlobStore {
        final Map<BlobId, byte[]> data = new HashMap<>();
        boolean failDelete;
        boolean failAfterPut;
        int deleteAttempts;

        public BlobDescriptor put(BlobId id, InputStream input) throws IOException {
            byte[] bytes = input.readAllBytes();
            if (data.putIfAbsent(id, bytes) != null) throw new IOException("duplicate blob");
            if (failAfterPut) throw new IOException("blob response lost");
            return new BlobDescriptor(id, bytes.length, CHECKSUM);
        }
        public Optional<BlobDescriptor> find(BlobId id) {
            var bytes = data.get(id);
            return bytes == null ? Optional.empty()
                    : Optional.of(new BlobDescriptor(id, bytes.length, CHECKSUM));
        }
        public InputStream open(BlobId id) throws IOException {
            var bytes = data.get(id);
            if (bytes == null) throw new IOException("missing blob");
            return new ByteArrayInputStream(bytes);
        }
        public boolean delete(BlobId id) throws IOException {
            deleteAttempts++;
            if (failDelete) throw new IOException("delete failed");
            return data.remove(id) != null;
        }
    }

    private final Journal journal = new Journal();
    private final Blobs blobs = new Blobs();

    private StorageCoordinator open() throws IOException {
        return StorageCoordinator.recoverAndOpen(journal, blobs, 3);
    }

    private FileRecord save(StorageCoordinator coordinator) throws IOException {
        return coordinator.save("test.bin", null, new ByteArrayInputStream(new byte[]{1, 2, 3}));
    }

    @Test void publicationResponseLostDoesNotDeleteCommittedBlob() throws Exception {
        try (var coordinator = open()) {
            journal.failAfterPublish = true;
            assertThrows(IOException.class, () -> save(coordinator));
            var record = coordinator.list(10, 0).getFirst();
            assertTrue(journal.pendingUploads().isEmpty());
            assertTrue(journal.pendingCleanups().isEmpty());
            assertEquals(0, blobs.deleteAttempts);
            try (var stream = coordinator.open(record.id())) {
                assertArrayEquals(new byte[]{1, 2, 3}, stream.readAllBytes());
            }
        }
        try (var recovered = open()) {
            assertEquals(1, recovered.list(10, 0).size());
            assertEquals(1, blobs.data.size());
        }
    }

    @Test void publicationFailureCompensatesUnpublishedBlob() throws Exception {
        try (var coordinator = open()) {
            journal.failBeforePublish = true;
            assertThrows(IOException.class, () -> save(coordinator));
            assertTrue(journal.files.isEmpty());
            assertTrue(journal.uploads.isEmpty());
            assertTrue(journal.cleanups.isEmpty());
            assertTrue(blobs.data.isEmpty());
        }
    }

    @Test void lostBlobResponseCompensatesPublishedPhysicalContent() throws Exception {
        try (var coordinator = open()) {
            blobs.failAfterPut = true;
            assertThrows(IOException.class, () -> save(coordinator));
            assertTrue(journal.files.isEmpty());
            assertTrue(journal.uploads.isEmpty());
            assertTrue(journal.cleanups.isEmpty());
            assertTrue(blobs.data.isEmpty());
        }
    }

    @Test void reservationResponseLostIsRecoveredOnRestart() throws Exception {
        try (var coordinator = open()) {
            journal.failAfterReserve = true;
            assertThrows(IOException.class, () -> save(coordinator));
            assertEquals(1, journal.uploads.size());
            assertTrue(blobs.data.isEmpty());
        }
        try (var recovered = open()) {
            assertTrue(journal.uploads.isEmpty());
            assertTrue(journal.cleanups.isEmpty());
            assertTrue(recovered.list(10, 0).isEmpty());
        }
    }

    @Test void failedCleanupRemainsDurableAndIsRetriedOnRestart() throws Exception {
        try (var coordinator = open()) {
            var record = save(coordinator);
            blobs.failDelete = true;
            assertThrows(IOException.class, () -> coordinator.delete(record.id()));
            assertTrue(coordinator.find(record.id()).isEmpty());
            assertEquals(1, journal.cleanups.size());
            assertEquals(1, blobs.data.size());
        }
        blobs.failDelete = false;
        try (var recovered = open()) {
            assertTrue(journal.cleanups.isEmpty());
            assertTrue(blobs.data.isEmpty());
        }
    }

    @Test void acknowledgementFailureRetriesAlreadyDeletedBlob() throws Exception {
        try (var coordinator = open()) {
            var record = save(coordinator);
            journal.failCleanupAck = true;
            assertThrows(IOException.class, () -> coordinator.delete(record.id()));
            assertTrue(blobs.data.isEmpty());
            assertEquals(1, journal.cleanups.size());
            journal.failCleanupAck = false;
            coordinator.retryCleanup();
            assertTrue(journal.cleanups.isEmpty());
            assertEquals(2, blobs.deleteAttempts);
        }
    }

    @Test void deletionWaitsForEveryReaderAndBlocksNewReaders() throws Exception {
        try (var coordinator = open()) {
            var record = save(coordinator);
            try (var first = coordinator.open(record.id());
                 var second = coordinator.open(record.id())) {
                assertTrue(coordinator.delete(record.id()));
                assertTrue(coordinator.find(record.id()).isEmpty());
                assertThrows(StoredFileNotFoundException.class, () -> coordinator.open(record.id()));
                coordinator.retryCleanup();
                assertEquals(1, blobs.data.size());
                assertThrows(IOException.class, coordinator::close);
                first.close();
                first.close();
                assertEquals(1, blobs.data.size());
                assertArrayEquals(new byte[]{1, 2, 3}, second.readAllBytes());
            }
            assertTrue(blobs.data.isEmpty());
            assertTrue(journal.cleanups.isEmpty());
            assertFalse(coordinator.delete(record.id()));
        }
    }

    @Test void recoveryAbandonsStagedUploadButPreservesPublishedFile() throws Exception {
        var pending = new UploadIntent(UUID.randomUUID(), BlobId.random(), "pending", "text/plain", Instant.now());
        journal.beginUpload(pending);
        blobs.put(pending.blobId(), new ByteArrayInputStream(new byte[]{1}));
        var published = new UploadIntent(UUID.randomUUID(), BlobId.random(), "published", "text/plain", Instant.now());
        journal.beginUpload(published);
        journal.publishUpload(published.fileId(), blobs.put(published.blobId(), new ByteArrayInputStream(new byte[]{2})));
        try (var coordinator = open()) {
            assertTrue(journal.uploads.isEmpty());
            assertTrue(journal.cleanups.isEmpty());
            assertTrue(blobs.find(pending.blobId()).isEmpty());
            assertTrue(blobs.find(published.blobId()).isPresent());
            assertTrue(coordinator.find(published.fileId()).isPresent());
        }
    }

    @Test void oversizedAndInterruptedUploadNeverPublishes() throws Exception {
        try (var coordinator = open()) {
            assertThrows(UploadTooLargeException.class, () ->
                    coordinator.save("large", null, new ByteArrayInputStream(new byte[4])));
            var broken = new InputStream() {
                @Override public int read() throws IOException { throw new IOException("broken"); }
            };
            assertThrows(IOException.class, () -> coordinator.save("broken", null, broken));
            assertTrue(journal.files.isEmpty());
            assertTrue(journal.uploads.isEmpty());
            assertTrue(journal.cleanups.isEmpty());
            assertTrue(blobs.data.isEmpty());
        }
    }
}
