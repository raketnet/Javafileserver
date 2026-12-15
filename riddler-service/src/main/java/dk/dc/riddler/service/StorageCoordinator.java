package dk.dc.riddler.service;

import dk.dc.riddler.core.*;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Compatibility adapter for composed storage. Requires externally enforced exclusive
 * ownership for its entire lifetime, including startup recovery and reader drain.
 * Not registered as a runtime provider until that ownership mechanism exists.
 */
public final class StorageCoordinator implements FileStorage {
    private final TransactionalMetadataRepository metadata;
    private final BlobStore blobs;
    private final UploadPolicy policy;
    private final Map<UUID, Integer> readers = new HashMap<>();
    private boolean closed;
    private StorageOwnership ownership;

    private StorageCoordinator(TransactionalMetadataRepository metadata, BlobStore blobs, long maxBytes) {
        this.metadata = Objects.requireNonNull(metadata);
        this.blobs = Objects.requireNonNull(blobs);
        this.policy = new UploadPolicy(maxBytes);
    }

    /** Caller must hold exclusive ownership. On failure caller retains both adapters. */
    public static StorageCoordinator recoverAndOpen(TransactionalMetadataRepository metadata,
                                                     BlobStore blobs, long maxBytes) throws IOException {
        var coordinator = new StorageCoordinator(metadata, blobs, maxBytes);
        for (var pending : metadata.pendingUploads()) {
            metadata.abandonUpload(pending.fileId());
        }
        for (var cleanup : metadata.pendingCleanups()) {
            coordinator.clean(cleanup);
        }
        return coordinator;
    }

    /** On success transfers ownership and both adapters to the coordinator. On failure caller owns them. */
    public static StorageCoordinator recoverAndOpen(TransactionalMetadataRepository metadata,
                                                     BlobStore blobs, long maxBytes,
                                                     StorageOwnership ownership) throws IOException {
        Objects.requireNonNull(ownership, "ownership").ensureHeld();
        var coordinator = recoverAndOpen(metadata, blobs, maxBytes);
        coordinator.ownership = ownership;
        return coordinator;
    }

    private void ensureOpen() throws IOException {
        if (closed) throw new IOException("Storage coordinator closed");
        if (ownership != null) ownership.ensureHeld();
    }

    @Override
    public synchronized FileRecord save(String name, String contentType, InputStream input) throws IOException {
        ensureOpen();
        Objects.requireNonNull(input);
        var intent = new UploadIntent(UUID.randomUUID(), BlobId.random(), name,
                contentType == null || contentType.isBlank() ? "application/octet-stream" : contentType,
                Instant.now().truncatedTo(ChronoUnit.MICROS));
        return publish(intent, input, null);
    }

    /** Offline import only, with the original identity and verified content. */
    public synchronized FileRecord importLegacy(FileRecord source, InputStream input) throws IOException {
        ensureOpen();
        Objects.requireNonNull(source);
        Objects.requireNonNull(input);
        var intent = new UploadIntent(source.id(), BlobId.random(), source.name(), source.contentType(),
                source.createdAt().truncatedTo(ChronoUnit.MICROS));
        if (!intent.name().equals(source.name())) throw new StorageException("Invalid legacy filename");
        if (source.size() < 0 || source.checksum() == null || !source.checksum().matches("[0-9a-f]{64}")) {
            throw new StorageException("Invalid legacy integrity metadata");
        }
        var expected = new FileRecord(source.id(), source.name(), source.contentType(), source.size(),
                source.checksum(), intent.createdAt());
        var existing = metadata.find(source.id());
        if (existing.isPresent()) {
            var file = existing.get();
            if (!file.toFileRecord().equals(expected)
                    || !blobs.find(file.blob().id()).filter(file.blob()::equals).isPresent()) {
                throw new StorageException("Existing destination file differs from legacy record: " + source.id());
            }
            verifyLegacySource(expected, input);
            return expected;
        }
        return publish(intent, input, expected);
    }

    private void verifyLegacySource(FileRecord expected, InputStream input) throws IOException {
        var digest = sha256();
        var stream = new java.security.DigestInputStream(policy.limit(input), digest);
        long size = stream.transferTo(java.io.OutputStream.nullOutputStream());
        if (size != expected.size()
                || !java.util.HexFormat.of().formatHex(digest.digest()).equals(expected.checksum())) {
            throw new StorageException("Legacy source content changed: " + expected.id());
        }
    }

    private static java.security.MessageDigest sha256() {
        try {
            return java.security.MessageDigest.getInstance("SHA-256");
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private FileRecord publish(UploadIntent intent, InputStream input, FileRecord expected) throws IOException {
        // A failed reservation can have an unknown outcome; leave it for recovery.
        metadata.beginUpload(intent);
        try {
            var descriptor = blobs.put(intent.blobId(), policy.limit(input));
            if (expected != null && (descriptor.size() != expected.size()
                    || !descriptor.checksum().equals(expected.checksum()))) {
                throw new StorageException("Legacy content does not match recorded integrity metadata");
            }
            ensureOpen();
            return metadata.publishUpload(intent.fileId(), descriptor).toFileRecord();
        } catch (IOException | RuntimeException failure) {
            // Only a confirmed pending reservation can be abandoned. A committed
            // publication must never lose its blob due to an ambiguous response.
            try {
                ensureOpen();
                var cleanup = metadata.abandonUpload(intent.fileId());
                if (cleanup.isPresent()) clean(cleanup.get());
            } catch (IOException | RuntimeException compensation) {
                failure.addSuppressed(compensation);
            }
            throw failure;
        }
    }

    @Override
    public synchronized Optional<FileRecord> find(UUID id) throws IOException {
        ensureOpen();
        return metadata.find(id).map(FileMetadata::toFileRecord);
    }

    @Override
    public synchronized List<FileRecord> list(int limit, int offset) throws IOException {
        ensureOpen();
        return metadata.list(limit, offset).stream().map(FileMetadata::toFileRecord).toList();
    }

    @Override
    public synchronized InputStream open(UUID id) throws IOException {
        ensureOpen();
        var file = metadata.find(id).orElseThrow(() -> new StoredFileNotFoundException(id));
        var input = blobs.open(file.blob().id());
        readers.merge(id, 1, Integer::sum);
        return new FilterInputStream(input) {
            private boolean released;

            @Override
            public synchronized void close() throws IOException {
                if (released) return;
                // If underlying close fails, retain the lease rather than assume
                // physical deletion is safe. Caller may retry closing.
                super.close();
                released = true;
                release(id);
            }
        };
    }

    private synchronized void release(UUID id) throws IOException {
        int count = readers.getOrDefault(id, 0);
        if (count > 1) {
            readers.put(id, count - 1);
            return;
        }
        readers.remove(id);
        ensureOpen();
        var cleanup = metadata.pendingCleanup(id);
        if (cleanup.isPresent()) clean(cleanup.get());
    }

    @Override
    public synchronized boolean delete(UUID id) throws IOException {
        ensureOpen();
        boolean visible = metadata.find(id).isPresent();
        var cleanup = metadata.beginDelete(id);
        if (cleanup.isPresent() && !readers.containsKey(id)) clean(cleanup.get());
        return visible;
    }

    private void clean(CleanupIntent cleanup) throws IOException {
        if (ownership != null) ownership.ensureHeld();
        blobs.delete(cleanup.blobId());
        metadata.completeCleanup(cleanup);
    }

    /** Retry durable cleanup without interfering with active downloads. */
    public synchronized void retryCleanup() throws IOException {
        ensureOpen();
        for (var cleanup : metadata.pendingCleanups()) {
            if (!readers.containsKey(cleanup.fileId())) clean(cleanup);
        }
    }

    @Override
    public synchronized void close() throws IOException {
        if (closed) return;
        if (!readers.isEmpty()) throw new IOException("Active download streams must close first");
        closed = true;
        try (metadata; blobs) {
            // Close both even if one fails. Retain ownership on adapter close failure.
        }
        if (ownership != null) ownership.close();
    }
}
