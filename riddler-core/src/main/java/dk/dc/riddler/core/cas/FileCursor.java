package dk.dc.riddler.core.cas;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Exclusive position in created-at descending, file ID ascending order. */
public record FileCursor(Instant createdAt, UUID fileId) {
    public FileCursor {
        Objects.requireNonNull(createdAt,"createdAt");
        Objects.requireNonNull(fileId,"fileId");
    }
}
