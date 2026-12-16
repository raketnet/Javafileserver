package dk.dc.riddler.core.cas;

import dk.dc.riddler.core.BlobId;
import java.io.IOException;
import java.util.List;

/** Read-only page of permanently retired and cleaned physical identities. */
@FunctionalInterface
public interface CleanedGenerationCatalog {
    List<BlobCleanup> cleanedPage(TenantId tenant, BlobId after, int limit) throws IOException;
}
