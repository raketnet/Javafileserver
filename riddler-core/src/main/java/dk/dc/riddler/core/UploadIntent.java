package dk.dc.riddler.core;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Durable reservation of a logical file and its exclusive physical blob. */
public record UploadIntent(UUID fileId, BlobId blobId, String name,
                           String contentType, Instant createdAt) {
    public UploadIntent {
        Objects.requireNonNull(fileId, "fileId");
        Objects.requireNonNull(blobId, "blobId");
        name = StorageUtil.safeName(name);
        Objects.requireNonNull(contentType, "contentType");
        Objects.requireNonNull(createdAt, "createdAt");
    }

    public FileMetadata metadata(BlobDescriptor descriptor) {
        Objects.requireNonNull(descriptor, "descriptor");
        if (!blobId.equals(descriptor.id())) {
            throw new IllegalArgumentException("Blob identity does not match upload intent");
        }
        return new FileMetadata(fileId, name, contentType, descriptor, createdAt);
    }
}
