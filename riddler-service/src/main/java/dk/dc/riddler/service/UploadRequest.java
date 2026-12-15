package dk.dc.riddler.service;

import dk.dc.riddler.core.StorageUtil;
import java.io.InputStream;
import java.util.Objects;

/** The caller retains ownership of content. */
public record UploadRequest(String name, String contentType, InputStream content) {
    public UploadRequest {
        name = StorageUtil.safeName(name);
        contentType = contentType == null || contentType.isBlank()
                ? "application/octet-stream" : contentType;
        Objects.requireNonNull(content, "content");
    }
}
