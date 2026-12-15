package dk.dc.riddler.service;

import dk.dc.riddler.core.*;
import dk.dc.riddler.core.cas.*;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Single-tenant compatibility facade for shared content. Owns the entire namespace
 * exclusively; publication, retirement and stream acquisition are serialized.
 * Physical stream reads occur outside the monitor.
 */
public final class DeduplicationCoordinator implements FileStorage {
    private final TenantId tenant;
    private final SharedContentRepository repository;
    private final BlobStore blobs;
    private final StorageOwnership ownership;
    private final UploadAdmissionController admission;
    private final UploadPolicy policy;
    private final ReaderLeaseManager readers;
    private final ContentVerifier verifier;
    private final UploadPublication publication;
    private final CleanupProcessor cleanup;
    private volatile boolean closed;
    private IOException closeFailure;

    private DeduplicationCoordinator(TenantId tenant, SharedContentRepository repository,
                                     BlobStore blobs, StorageOwnership ownership, long maxBytes, int maxConcurrent, long byteBudget) {
        this.tenant = Objects.requireNonNull(tenant);
        this.repository = Objects.requireNonNull(repository);
        this.blobs = Objects.requireNonNull(blobs);
        this.ownership = Objects.requireNonNull(ownership);
        this.policy = new UploadPolicy(maxBytes);
        this.admission = new UploadAdmissionController(maxConcurrent,byteBudget,maxBytes);
        this.readers = new ReaderLeaseManager(this);
        this.verifier = new ContentVerifier(tenant,blobs,policy);
        this.publication = new UploadPublication(tenant,repository,blobs,policy,verifier,this::ensureOpen);
        this.cleanup = new CleanupProcessor(tenant,repository,blobs,readers,this::ensureOpen);
    }

    /** Caller owns all resources on failure; ownership transfers on success. */
    public static DeduplicationCoordinator recoverAndOpen(TenantId tenant, SharedContentRepository repository,
                                                          BlobStore blobs, StorageOwnership ownership,
                                                          long maxBytes) throws IOException {
        return recoverAndOpen(tenant,repository,blobs,ownership,maxBytes,32,
                maxBytes > Long.MAX_VALUE/32 ? Long.MAX_VALUE : maxBytes*32);
    }

    public static DeduplicationCoordinator recoverAndOpen(TenantId tenant, SharedContentRepository repository,
            BlobStore blobs, StorageOwnership ownership,long maxBytes,int maxConcurrent,long byteBudget) throws IOException {
        var coordinator = new DeduplicationCoordinator(tenant, repository, blobs, ownership, maxBytes,maxConcurrent,byteBudget);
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

    @Override public FileRecord save(String name, String contentType, InputStream input)
            throws IOException {
        ensureOpen();
        Objects.requireNonNull(input);
        var upload = new CandidateUpload(tenant, UUID.randomUUID(), UUID.randomUUID(), BlobId.random(),
                name, contentType == null || contentType.isBlank() ? "application/octet-stream" : contentType,
                Instant.now().truncatedTo(ChronoUnit.MICROS));
        try (var permit = admission.acquire()) {
            ensureOpen();
            return publication.publish(upload,input,null,this);
        }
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
            verifier.verifySource(expected,input);
            return expected;
        }
        try (var permit = admission.acquire()) {
            return publication.publish(upload,input,expected,this);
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
        return readers.open(blobs,blob);
    }

    @Override public synchronized boolean delete(UUID id) throws IOException {
        ensureOpen();
        return repository.detach(tenant, id);
    }

    public synchronized void retryCleanup() throws IOException {
        ensureOpen();
        cleanup.retry();
    }

    public synchronized GarbageCollector.Batch cleanupBatch(int batchSize) throws IOException {
        ensureOpen();
        return cleanup.batch(batchSize);
    }

    @Override public synchronized void close() throws IOException {
        if (closed) {
            if (closeFailure != null) throw new IOException("Previous storage shutdown failed; ownership uncertain or retained",closeFailure);
            return;
        }
        if (!readers.isEmpty()) throw new IOException("Active download streams must close first");
        admission.stopAdmission();
        if (admission.snapshot().active()!=0) throw new IOException("Active uploads must finish before shutdown; retry close");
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
