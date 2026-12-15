package dk.dc.riddler.core;

import java.util.Objects;
import java.util.UUID;

/** Opaque physical content identity; independent of the logical file identity. */
public record BlobId(UUID value) {
    public BlobId {
        Objects.requireNonNull(value, "value");
    }

    public static BlobId random() {
        return new BlobId(UUID.randomUUID());
    }
}
