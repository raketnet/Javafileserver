package dk.dc.riddler.core;

import dk.dc.riddler.core.cas.FileCursor;
import java.io.IOException;
import java.util.List;

/** Optional cursor capability of a tenant-bound storage. */
public interface FilePageReader {
    boolean supportsFilePages();
    List<FileRecord> listAfter(FileCursor after,int limit) throws IOException;
}
