package dk.dc.riddler.core.cas;

import java.io.IOException;
import java.util.List;

/** Optional catalog capability; pages are not a transactional snapshot. */
public interface SharedFilePageReader {
    /** Null cursor starts at the beginning. Only visible files of the tenant are returned. */
    List<SharedFileMetadata> listAfter(TenantId tenant, FileCursor after, int limit) throws IOException;
}
