package dk.dc.riddler.core;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Logical metadata persistence. Mutations are atomic within this repository only.
 * No cross-store transaction or physical blob deletion is implied.
 */
public interface MetadataRepository extends AutoCloseable {
    /** Inserts published metadata; never replaces an existing identity. */
    void insert(FileMetadata metadata) throws IOException;

    Optional<FileMetadata> find(UUID id) throws IOException;

    /** Stable order: creation time descending, then logical identity ascending. */
    List<FileMetadata> list(int limit, int offset) throws IOException;

    /** Removes logical metadata, not content; empty if already absent. */
    Optional<FileMetadata> remove(UUID id) throws IOException;

    @Override
    default void close() throws IOException {}
}
