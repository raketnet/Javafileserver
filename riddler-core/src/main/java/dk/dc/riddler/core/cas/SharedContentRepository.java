package dk.dc.riddler.core.cas;

import dk.dc.riddler.core.BlobDescriptor;
import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Atomic catalog, reference and journal transitions for shared immutable content.
 * Separate from the phase 3 exclusive-blob repository. Mutations may have unknown
 * commit outcomes; reconcile by tenant and operation ID before compensation.
 * No database transaction spans streaming I/O. Caller holds exclusive coordinator
 * ownership and pins compared generations until publication returns.
 */
public interface SharedContentRepository extends AutoCloseable {
    /** Reject reused operation/physical identities and pending or ever-published file IDs.
     * A never-published abandoned logical ID may be reserved with fresh operation and blob IDs. */
    void reserve(CandidateUpload upload) throws IOException;

    Optional<CandidateUpload> pending(TenantId tenant, UUID operationId) throws IOException;

    /** Durable publication receipt survives logical deletion; IDs cannot be reused. */
    Optional<SharedFileMetadata> publication(TenantId tenant, UUID operationId) throws IOException;

    Optional<BlobReference> active(ContentKey key) throws IOException;

    /**
     * Publish candidate as a fresh generation only if no active generation exists.
     * Otherwise Retry without changing the reservation. Candidate must match intent.
     * Atomically create reference, file and publication receipt.
     */
    PublicationResult publishNew(TenantId tenant, UUID operationId, BlobDescriptor candidate) throws IOException;

    /**
     * Caller must first verify full candidate bytes equal the pinned expected generation.
     * Recheck candidate identity, tenant, key and exact active generation atomically.
     * On mismatch of active generation return Retry without changing reservation.
     * On success atomically attach reference, publish receipt and enqueue candidate cleanup.
     */
    PublicationResult attachVerified(TenantId tenant, UUID operationId, BlobDescriptor candidate,
                                     BlobReference expected) throws IOException;

    /** Abandon only a pending reservation and enqueue its physical cleanup atomically. */
    void abandon(TenantId tenant, UUID operationId) throws IOException;

    Optional<SharedFileMetadata> find(TenantId tenant, UUID fileId) throws IOException;

    List<SharedFileMetadata> list(TenantId tenant, int limit, int offset) throws IOException;

    /** Hide reference; if last, retire generation and enqueue physical cleanup atomically. */
    boolean detach(TenantId tenant, UUID fileId) throws IOException;

    List<CandidateUpload> pendingUploads(TenantId tenant) throws IOException;

    /** Ordered keyset page of pending operations; null cursor starts at beginning. */
    List<CandidateUpload> pendingPage(TenantId tenant, UUID after, int limit) throws IOException;

    List<BlobCleanup> pendingCleanups(TenantId tenant) throws IOException;

    /** Ordered keyset page; after is exclusive, null starts at the beginning. */
    List<BlobCleanup> cleanupPage(TenantId tenant, dk.dc.riddler.core.BlobId after, int limit) throws IOException;

    /** Caller confirms physical absence and reader drain; reject active or mismatched identities. */
    void completeCleanup(BlobCleanup cleanup) throws IOException;

    @Override void close() throws IOException;
}
