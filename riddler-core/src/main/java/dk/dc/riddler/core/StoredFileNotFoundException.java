package dk.dc.riddler.core;

import java.util.UUID;

/** No stored file exists for the requested identifier. */
public final class StoredFileNotFoundException extends StorageException {
    public StoredFileNotFoundException(UUID id) {
        super("File not found: " + id);
    }
}
