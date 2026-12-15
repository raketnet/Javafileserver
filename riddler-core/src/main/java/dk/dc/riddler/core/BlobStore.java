package dk.dc.riddler.core;

import java.io.IOException;
import java.io.InputStream;
import java.util.Optional;

/**
 * Immutable physical content storage. Implementations must not expose partial writes.
 * A failed write may have an uncertain outcome; inspect by the supplied identity.
 * The caller owns upload and returned download streams.
 */
public interface BlobStore extends AutoCloseable {
    /** Publishes a new blob at the supplied identity; never overwrites an existing blob. */
    BlobDescriptor put(BlobId id, InputStream content) throws IOException;

    Optional<BlobDescriptor> find(BlobId id) throws IOException;

    /** Opens published content, or throws an IOException when absent. */
    InputStream open(BlobId id) throws IOException;

    /** Idempotent physical deletion; true if content was removed. */
    boolean delete(BlobId id) throws IOException;

    @Override
    default void close() throws IOException {}
}
