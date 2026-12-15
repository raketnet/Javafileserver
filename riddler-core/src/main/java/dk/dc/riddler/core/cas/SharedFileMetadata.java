package dk.dc.riddler.core.cas;

import dk.dc.riddler.core.FileMetadata;
import dk.dc.riddler.core.FileRecord;
import java.util.Objects;

/** A visible logical file and its tenant-scoped physical reference. */
public record SharedFileMetadata(TenantId tenant, FileMetadata file, BlobReference reference) {
    public SharedFileMetadata {
        Objects.requireNonNull(tenant, "tenant");
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(reference, "reference");
        if (!tenant.equals(reference.key().tenant()) || !file.blob().equals(reference.blob())) {
            throw new IllegalArgumentException("Reference does not belong to file and tenant");
        }
    }

    public FileRecord toFileRecord() { return file.toFileRecord(); }
}
