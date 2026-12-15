package dk.dc.riddler.core;

import java.io.IOException;

/** No upload permit available; retry after current operations complete. */
public final class UploadCapacityException extends IOException {
    public UploadCapacityException() { super("Upload capacity exhausted"); }
}
