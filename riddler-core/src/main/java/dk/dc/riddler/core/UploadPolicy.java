package dk.dc.riddler.core;

import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;

/** Shared byte limit for HTTP and embedded storage clients. */
public final class UploadPolicy {
    public static final long DEFAULT_MAX_BYTES = 25L * 1024 * 1024;
    private final long maxBytes;

    public UploadPolicy(long maxBytes) {
        if (maxBytes <= 0 || maxBytes == Long.MAX_VALUE) {
            throw new IllegalArgumentException("Invalid upload limit");
        }
        this.maxBytes = maxBytes;
    }

    /** The caller retains ownership of the source stream. */
    public InputStream limit(InputStream source) {
        Objects.requireNonNull(source, "source");
        return new InputStream() {
            private long count;
            private boolean exceeded;

            private void ensureAllowed() throws UploadTooLargeException {
                if (exceeded) {
                    throw new UploadTooLargeException(maxBytes);
                }
            }

            private void account(int bytes) throws UploadTooLargeException {
                if (bytes > maxBytes - count) {
                    exceeded = true;
                    throw new UploadTooLargeException(maxBytes);
                }
                count += bytes;
            }

            @Override
            public int read() throws IOException {
                ensureAllowed();
                int value = source.read();
                if (value != -1) {
                    account(1);
                }
                return value;
            }

            @Override
            public int read(byte[] buffer, int offset, int length) throws IOException {
                Objects.checkFromIndexSize(offset, length, buffer.length);
                if (length == 0) {
                    return 0;
                }
                ensureAllowed();
                int allowed = (int) Math.min(length, maxBytes - count + 1);
                int bytes = source.read(buffer, offset, allowed);
                if (bytes > 0) {
                    account(bytes);
                }
                return bytes;
            }
        };
    }
}
