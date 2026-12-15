package dk.dc.riddler.core;

import java.io.IOException;

/**
 * Exclusive ownership of a storage namespace. Must remain held for the complete
 * lifetime of the coordinator. Implementations must not silently reacquire a lost lock.
 */
public interface StorageOwnership extends AutoCloseable {
    void ensureHeld() throws IOException;

    @Override
    void close() throws IOException;
}
