package dk.dc.riddler.core.cas;

import dk.dc.riddler.core.BlobDescriptor;
import java.util.Objects;

/** One immutable physical generation of a tenant-scoped content address. */
public record BlobReference(ContentKey key, BlobDescriptor blob) {
    public BlobReference {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(blob, "blob");
        if (!key.matches(blob)) throw new IllegalArgumentException("Content identity mismatch");
    }
}
