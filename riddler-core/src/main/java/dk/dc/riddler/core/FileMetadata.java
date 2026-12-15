package dk.dc.riddler.core;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Logical file metadata, linked to immutable physical content. */
public record FileMetadata(UUID id, String name, String contentType, BlobDescriptor blob,
                           Instant createdAt) {
    public FileMetadata {
        Objects.requireNonNull(id, "id");
        name = StorageUtil.safeName(name);
        Objects.requireNonNull(contentType, "contentType");
        Objects.requireNonNull(blob, "blob");
        Objects.requireNonNull(createdAt, "createdAt");
    }

    public FileRecord toFileRecord() {
        return new FileRecord(id, name, contentType, blob.size(), blob.checksum(), createdAt);
    }
}
