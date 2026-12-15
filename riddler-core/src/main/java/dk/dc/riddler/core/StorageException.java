package dk.dc.riddler.core;

import java.io.IOException;

/** Storage operation failed. */
public class StorageException extends IOException {
    public StorageException(String message) {
        super(message);
    }

    public StorageException(String message, Throwable cause) {
        super(message, cause);
    }
}
