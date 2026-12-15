package dk.dc.riddler.core;

import java.util.Objects;

/** Integrity information for an immutable, successfully published blob. */
public record BlobDescriptor(BlobId id, long size, String checksum) {
    public BlobDescriptor {
        Objects.requireNonNull(id, "id");
        if (size < 0) throw new IllegalArgumentException("Negative blob size");
        if (checksum == null || !checksum.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("Expected lowercase SHA-256 checksum");
        }
    }
}
