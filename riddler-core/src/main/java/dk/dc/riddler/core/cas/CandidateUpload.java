package dk.dc.riddler.core.cas;

import dk.dc.riddler.core.BlobId;
import dk.dc.riddler.core.FileMetadata;
import dk.dc.riddler.core.StorageUtil;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Durable reservation; logical identity, operation and candidate have separate lifecycles. */
public record CandidateUpload(TenantId tenant, UUID operationId, UUID fileId,
                              BlobId candidateId, String name, String contentType, Instant createdAt) {
    public CandidateUpload {
        Objects.requireNonNull(tenant, "tenant");
        Objects.requireNonNull(operationId, "operationId");
        Objects.requireNonNull(fileId, "fileId");
        Objects.requireNonNull(candidateId, "candidateId");
        name = StorageUtil.safeName(name);
        Objects.requireNonNull(contentType, "contentType");
        Objects.requireNonNull(createdAt, "createdAt");
    }

    public SharedFileMetadata metadata(BlobReference reference) {
        return new SharedFileMetadata(tenant,
                new FileMetadata(fileId, name, contentType, reference.blob(), createdAt), reference);
    }
}
