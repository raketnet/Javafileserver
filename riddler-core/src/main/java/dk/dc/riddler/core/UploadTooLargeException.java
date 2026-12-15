package dk.dc.riddler.core;

import java.io.IOException;

/** The upload exceeds the configured maximum number of bytes. */
public final class UploadTooLargeException extends IOException {
    public UploadTooLargeException(long maxBytes) {
        super("Upload exceeds " + maxBytes + " bytes");
    }
}
