package dk.dc.riddler.service;

import dk.dc.riddler.core.FileRecord;
import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;

/** Owns the download stream; the caller must close the handle or its stream. */
public record DownloadHandle(FileRecord metadata, InputStream content) implements AutoCloseable {
    public DownloadHandle {
        Objects.requireNonNull(metadata, "metadata");
        Objects.requireNonNull(content, "content");
    }

    @Override
    public void close() throws IOException {
        content.close();
    }
}
