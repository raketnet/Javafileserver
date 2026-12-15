package dk.dc.riddler.core;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Read-only view of pending durable operations, including after process restart. */
public interface OperationJournal {
    Optional<UploadIntent> pendingUpload(UUID fileId) throws IOException;
    Optional<CleanupIntent> pendingCleanup(UUID fileId) throws IOException;

    /** Snapshots for recovery under exclusive coordinator ownership. */
    List<UploadIntent> pendingUploads() throws IOException;
    List<CleanupIntent> pendingCleanups() throws IOException;
}
