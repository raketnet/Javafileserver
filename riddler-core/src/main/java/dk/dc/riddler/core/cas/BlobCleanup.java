package dk.dc.riddler.core.cas;

import dk.dc.riddler.core.BlobId;
import java.util.Objects;

/** Cleanup of an exact unused or retired physical generation, not a logical file. */
public record BlobCleanup(TenantId tenant, BlobId blobId) {
    public BlobCleanup {
        Objects.requireNonNull(tenant, "tenant");
        Objects.requireNonNull(blobId, "blobId");
    }
}
