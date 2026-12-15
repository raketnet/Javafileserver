package dk.dc.riddler.core;

import java.io.IOException;
import java.util.Optional;
import java.util.UUID;

/**
 * Metadata and operation journal sharing one durable transaction boundary.
 * Phase 3 assumes exclusive blob ownership and one active coordinator per store pair.
 * Every mutation is atomic and durable before successful return. An IOException may
 * indicate an unknown commit outcome; callers must reconcile before cleanup.
 * Logical and physical identities must never be reused by the coordinator.
 */
public interface TransactionalMetadataRepository extends MetadataRepository, OperationJournal {
    /**
     * Reserve both identities before writing content. Reject collisions with
     * published files and pending operations, including physical blob collisions.
     */
    void beginUpload(UploadIntent intent) throws IOException;

    /**
     * Atomically publish metadata derived from the pending intent and remove
     * that intent. Reject absent reservations and mismatched descriptors.
     */
    FileMetadata publishUpload(UUID fileId, BlobDescriptor descriptor) throws IOException;

    /**
     * Atomically replace a pending upload with a cleanup obligation.
     * Return empty if no upload is pending; never modify a published file.
     */
    Optional<CleanupIntent> abandonUpload(UUID fileId) throws IOException;

    /**
     * Atomically hide published metadata and create a cleanup obligation.
     * If cleanup is already pending, return that obligation.
     * If neither exists, return empty. Never affect an active upload.
     */
    Optional<CleanupIntent> beginDelete(UUID fileId) throws IOException;

    /**
     * Acknowledge cleanup only after physical absence is confirmed and readers
     * have drained. Reject a mismatched blob identity. Absent intent is a no-op.
     */
    void completeCleanup(CleanupIntent intent) throws IOException;

    /** Direct insertion bypasses the journal and is prohibited. */
    @Override
    default void insert(FileMetadata metadata) throws IOException {
        throw new UnsupportedOperationException("Use beginUpload and publishUpload");
    }

    /** Direct removal bypasses the journal and is prohibited. */
    @Override
    default Optional<FileMetadata> remove(UUID id) throws IOException {
        throw new UnsupportedOperationException("Use beginDelete");
    }
}
