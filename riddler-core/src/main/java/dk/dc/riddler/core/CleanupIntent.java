package dk.dc.riddler.core;

import java.util.Objects;
import java.util.UUID;

/** Durable obligation to remove an exclusively owned physical blob. */
public record CleanupIntent(UUID fileId, BlobId blobId) {
    public CleanupIntent {
        Objects.requireNonNull(fileId, "fileId");
        Objects.requireNonNull(blobId, "blobId");
    }
}
