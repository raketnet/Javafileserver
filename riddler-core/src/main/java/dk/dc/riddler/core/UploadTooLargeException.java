package dk.dc.riddler.core;

/** The upload exceeds the configured maximum number of bytes. */
public final class UploadTooLargeException extends StorageException {
    public UploadTooLargeException(long maxBytes) {
        super("Upload exceeds " + maxBytes + " bytes");
    }
}
