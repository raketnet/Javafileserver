package dk.dc.riddler.core;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * File operations for a configured storage namespace.
 * Implementations used by the server must support concurrent requests.
 * The composition root owns the storage lifecycle; callers must finish
 * operations and release download streams before closing storage.
 * Adapter-specific concurrency and recovery guarantees are documented separately.
 */
public interface FileStorage extends AutoCloseable {
    /** Saves content up to the configured limit. Caller owns the input stream. */
    FileRecord save(String name, String contentType, InputStream input) throws IOException;
    /** Returns visible metadata, or empty when the file is absent. */
    Optional<FileRecord> find(UUID id) throws IOException;
    /** Lists visible files using adapter-defined ordering and nonnegative pagination. */
    List<FileRecord> list(int limit, int offset) throws IOException;
    /** Caller must close the returned stream, including on failure. */
    InputStream open(UUID id) throws IOException;
    /** Removes the logical file; physical reclamation may be asynchronous. */
    boolean delete(UUID id) throws IOException;
    /** Releases owned resources. Lifecycle owner must not close during active use. */
    @Override
    default void close() throws Exception {
    }
}
