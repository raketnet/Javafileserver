package dk.dc.riddler.core;

import dk.dc.riddler.core.cas.FileCursor;
import java.io.IOException;
import java.util.List;

/**
 * Optional cursor capability of a tenant-bound storage.
 * Pages are ordered by creation time descending, then file ID ascending.
 * A null cursor starts at the beginning; subsequent pages exclude the cursor.
 * Pages are not a transactional snapshot across requests.
 */
public interface FilePageReader {
    /** Whether the configured backing catalog supports cursor pagination. */
    boolean supportsFilePages();
    /** Returns at most limit visible files; limit must be positive and within adapter bounds. */
    List<FileRecord> listAfter(FileCursor after, int limit) throws IOException;
}
