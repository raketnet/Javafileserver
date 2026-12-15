package dk.dc.riddler.core.cas;

import java.util.Objects;

/** A successful publication or a retry caused by a changed catalog generation. */
public sealed interface PublicationResult {
    record Published(SharedFileMetadata metadata) implements PublicationResult {
        public Published { Objects.requireNonNull(metadata, "metadata"); }
    }

    record Retry() implements PublicationResult {}
}
