package dk.dc.riddler.core.cas;

import dk.dc.riddler.core.BlobDescriptor;
import java.util.Objects;

/** Tenant-scoped content address; not a physical storage path. */
public record ContentKey(TenantId tenant, String checksum, long size) {
    public ContentKey {
        Objects.requireNonNull(tenant, "tenant");
        if (checksum == null || !checksum.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("Expected lowercase SHA-256 checksum");
        }
        if (size < 0) throw new IllegalArgumentException("Negative content size");
    }

    public static ContentKey from(TenantId tenant, BlobDescriptor descriptor) {
        return new ContentKey(tenant, descriptor.checksum(), descriptor.size());
    }

    public boolean matches(BlobDescriptor descriptor) {
        return size == descriptor.size() && checksum.equals(descriptor.checksum());
    }
}
