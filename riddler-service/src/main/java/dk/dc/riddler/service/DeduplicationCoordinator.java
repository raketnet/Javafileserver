package dk.dc.riddler.service;

import dk.dc.riddler.core.*;
import dk.dc.riddler.core.cas.*;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Single-tenant compatibility facade for shared content. Owns the entire namespace
 * exclusively; all mutation and stream acquisition is serialized initially.
 * Physical stream reads occur outside the monitor.
 */
public final class DeduplicationCoordinator implements FileStorage {
    private final TenantId tenant;
    private final SharedContentRepository repository;
    private final BlobStore blobs;
    private final StorageOwnership ownership;
    private final UploadPolicy policy;
    private final Map<BlobId, Integer> readers = new HashMap<>();
    private boolean closed;
    private IOException closeFailure;
    private BlobId cleanupCursor;

    private DeduplicationCoordinator(TenantId tenant, SharedContentRepository repository,
                                     BlobStore blobs, StorageOwnership ownership, long maxBytes) {
        this.tenant = Objects.requireNonNull(tenant);
        this.repository = Objects.requireNonNull(repository);
        this.blobs = Objects.requireNonNull(blobs);
        this.ownership = Objects.requireNonNull(ownership);
        this.policy = new UploadPolicy(maxBytes);
    }

    /** Caller owns all resources on failure; ownership transfers on success. */
    public static DeduplicationCoordinator recoverAndOpen(TenantId tenant, SharedContentRepository repository,
                                                          BlobStore blobs, StorageOwnership ownership,
                                                          long maxBytes) throws IOException {
        var coordinator = new DeduplicationCoordinator(tenant, repository, blobs, ownership, maxBytes);
        coordinator.ensureOpen();
        for (var pending : repository.pendingUploads(tenant)) {
            coordinator.ensureOpen();
            repository.abandon(tenant, pending.operationId());
        }
        coordinator.retryCleanup();
        return coordinator;
    }

    private void ensureOpen() throws IOException {
        if (closed) throw new IOException("Deduplication coordinator closed");
        ownership.ensureHeld();
    }

    @Override public synchronized FileRecord save(String name, String contentType, InputStream input)
            throws IOException {
        ensureOpen();
        Objects.requireNonNull(input);
        var upload = new CandidateUpload(tenant, UUID.randomUUID(), UUID.randomUUID(), BlobId.random(),
                name, contentType == null || contentType.isBlank() ? "application/octet-stream" : contentType,
                Instant.now().truncatedTo(ChronoUnit.MICROS));
        return publish(upload,input,null);
    }

    /** Offline import only; preserves logical identity and verifies source bytes. */
    public synchronized FileRecord importLegacy(FileRecord source, InputStream input) throws IOException {
        ensureOpen();
        Objects.requireNonNull(source);
        Objects.requireNonNull(input);
        var upload = new CandidateUpload(tenant,UUID.randomUUID(),source.id(),BlobId.random(),
                source.name(),source.contentType(),source.createdAt().truncatedTo(ChronoUnit.MICROS));
        if (!upload.name().equals(source.name()) || source.size()<0
                || source.checksum()==null || !source.checksum().matches("[0-9a-f]{64}"))
            throw new StorageException("Invalid source metadata");
        var expected = new FileRecord(source.id(),source.name(),source.contentType(),source.size(),
                source.checksum(),upload.createdAt());
        var existing = repository.find(tenant,source.id());
        if (existing.isPresent()) {
            var file = existing.get();
            if (!file.toFileRecord().equals(expected)
                    || blobs.find(file.reference().blob().id()).filter(file.reference().blob()::equals).isEmpty())
                throw new StorageException("Destination differs from source: "+source.id());
            verifySource(expected,input);
            return expected;
        }
        return publish(upload,input,expected);
    }

    private void verifySource(FileRecord expected, InputStream input) throws IOException {
        try {
            var digest = java.security.MessageDigest.getInstance("SHA-256");
            var stream = new java.security.DigestInputStream(policy.limit(input),digest);
            long size = stream.transferTo(java.io.OutputStream.nullOutputStream());
            if (size != expected.size() || !HexFormat.of().formatHex(digest.digest()).equals(expected.checksum()))
                throw new StorageException("Source bytes differ from metadata");
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private FileRecord publish(CandidateUpload upload, InputStream input, FileRecord expected) throws IOException {
        // Unknown reservation outcomes are recovered on exclusive restart.
        repository.reserve(upload);
        try {
            var candidate = blobs.put(upload.candidateId(), policy.limit(input));
            if (!upload.candidateId().equals(candidate.id())) {
                throw new StorageException("Blob store returned a different candidate identity");
            }
            if (expected != null && (candidate.size()!=expected.size()
                    || !candidate.checksum().equals(expected.checksum())))
                throw new StorageException("Source content does not match recorded integrity metadata");
            var key = ContentKey.from(tenant, candidate);
            for (int attempt = 0; attempt < 8; attempt++) {
                ensureOpen();
                var current = repository.active(key);
                PublicationResult result;
                if (current.isEmpty()) {
                    result = repository.publishNew(tenant, upload.operationId(), candidate);
                } else {
                    var winner = current.get();
                    verifyEqual(candidate, winner);
                    ensureOpen();
                    result = repository.attachVerified(tenant, upload.operationId(), candidate, winner);
                }
                if (result instanceof PublicationResult.Published published) {
                    // Cleanup is intentionally deferred. Publication is already durable.
                    return published.metadata().toFileRecord();
                }
            }
            throw new StorageException("Content catalog changed repeatedly");
        } catch (IOException | RuntimeException failure) {
            try {
                ensureOpen();
                // Conditional abandon is harmless if publication actually committed.
                repository.abandon(tenant, upload.operationId());
            } catch (IOException | RuntimeException compensation) {
                failure.addSuppressed(compensation);
            }
            throw failure;
        }
    }

    /** The coordinator monitor prevents retirement/deletion throughout comparison and attach. */
    private void verifyEqual(BlobDescriptor candidate, BlobReference winner) throws IOException {
        if (!winner.key().equals(ContentKey.from(tenant, candidate))) {
            throw new StorageException("Content catalog returned an inconsistent key");
        }
        try (var first = blobs.open(candidate.id()); var second = blobs.open(winner.blob().id())) {
            byte[] a = new byte[8192], b = new byte[8192];
            long count = 0;
            while (true) {
                int n = first.readNBytes(a, 0, a.length);
                int m = second.readNBytes(b, 0, b.length);
                if (n != m || !Arrays.equals(a, 0, n, b, 0, m)) {
                    throw new StorageException("Content collision or corrupt existing blob");
                }
                if (n == 0) break;
                if (n > candidate.size() - count) throw new StorageException("Content exceeds descriptor size");
                count += n;
            }
            if (count != candidate.size()) throw new StorageException("Content size mismatch");
        }
    }

    @Override public synchronized Optional<FileRecord> find(UUID id) throws IOException {
        ensureOpen();
        return repository.find(tenant, id).map(SharedFileMetadata::toFileRecord);
    }

    @Override public synchronized List<FileRecord> list(int limit, int offset) throws IOException {
        ensureOpen();
        return repository.list(tenant, limit, offset).stream().map(SharedFileMetadata::toFileRecord).toList();
    }

    @Override public synchronized InputStream open(UUID id) throws IOException {
        ensureOpen();
        var file = repository.find(tenant, id).orElseThrow(() -> new StoredFileNotFoundException(id));
        BlobId blob = file.reference().blob().id();
        var input = blobs.open(blob);
        readers.merge(blob, 1, Integer::sum);
        return new FilterInputStream(input) {
            private boolean released;
            @Override public synchronized void close() throws IOException {
                if (released) return;
                super.close();
                released = true;
                release(blob);
            }
        };
    }

    private synchronized void release(BlobId blob) {
        readers.computeIfPresent(blob, (id, count) -> count == 1 ? null : count - 1);
    }

    @Override public synchronized boolean delete(UUID id) throws IOException {
        ensureOpen();
        return repository.detach(tenant, id);
    }

    /** Retired generations are never reattached. Cleanup can be repeated after failure. */
    public synchronized void retryCleanup() throws IOException {
        ensureOpen();
        for (var cleanup : repository.pendingCleanups(tenant)) {
            if (!tenant.equals(cleanup.tenant())) throw new StorageException("Unexpected cleanup tenant");
            if (readers.containsKey(cleanup.blobId())) continue;
            ensureOpen();
            blobs.delete(cleanup.blobId());
            ensureOpen();
            repository.completeCleanup(cleanup);
        }
    }

    /**
     * Process at most batchSize cleanup attempts, rotating past pinned or failed
     * entries. Both the journal query and physical work are bounded.
     */
    public synchronized GarbageCollector.Batch cleanupBatch(int batchSize) throws IOException {
        ensureOpen();
        if (batchSize < 1) throw new IllegalArgumentException("Invalid batch size");
        var pending = repository.cleanupPage(tenant,cleanupCursor,batchSize);
        if (pending.isEmpty() && cleanupCursor != null) {
            cleanupCursor = null;
            pending = repository.cleanupPage(tenant,null,batchSize);
        }
        int completed = 0, pinned = 0, failed = 0;
        for (int i = 0; i < pending.size(); i++) {
            var cleanup = pending.get(i);
            if (!tenant.equals(cleanup.tenant())) throw new StorageException("Unexpected cleanup tenant");
            cleanupCursor = cleanup.blobId();
            if (readers.containsKey(cleanup.blobId())) {
                pinned++;
                continue;
            }
            ensureOpen();
            try {
                blobs.delete(cleanup.blobId());
                ensureOpen();
                repository.completeCleanup(cleanup);
                completed++;
            } catch (IOException failure) {
                // Lost ownership must abort the batch, not merely count as a retry.
                ensureOpen();
                failed++;
                System.getLogger(getClass().getName()).log(System.Logger.Level.WARNING,
                        "CAS cleanup failed for physical generation " + cleanup.blobId(), failure);
            }
        }
        return new GarbageCollector.Batch(completed,pinned,failed);
    }

    @Override public synchronized void close() throws IOException {
        if (closed) {
            if (closeFailure != null) throw new IOException("Previous storage shutdown failed; ownership uncertain or retained",closeFailure);
            return;
        }
        if (!readers.isEmpty()) throw new IOException("Active download streams must close first");
        closed = true;
        try {
            try (repository; blobs) {
                // Retain exclusive ownership if an adapter fails to close.
            }
            ownership.close();
        } catch (IOException | RuntimeException failure) {
            closeFailure = new IOException("Storage shutdown failed",failure);
            throw failure;
        }
    }
}
