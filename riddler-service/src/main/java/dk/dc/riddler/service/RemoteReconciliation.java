package dk.dc.riddler.service;

import dk.dc.riddler.core.*;
import dk.dc.riddler.core.cas.*;
import java.io.IOException;
import java.util.Objects;

/**
 * Repeatedly sweeps permanent CLEANED identities, never live candidates.
 * Caller owns adapters and must stop this task before closing them.
 */
public final class RemoteReconciliation {
    private final TenantId tenant;
    private final CleanedGenerationCatalog catalog;
    private final BlobStore blobs;
    private final StorageOwnership ownership;
    private BlobId cursor;

    public RemoteReconciliation(TenantId tenant,CleanedGenerationCatalog catalog,BlobStore blobs,
                                StorageOwnership ownership) {
        this.tenant=Objects.requireNonNull(tenant);
        this.catalog=Objects.requireNonNull(catalog);
        this.blobs=Objects.requireNonNull(blobs);
        this.ownership=Objects.requireNonNull(ownership);
    }

    /** At most limit physical delete attempts. Failed identities are retried on later rotations. */
    public synchronized GarbageCollector.Batch batch(int limit) throws IOException {
        if(limit<1 || limit>10000) throw new IllegalArgumentException("Invalid reconciliation batch");
        ownership.ensureHeld();
        var page=catalog.cleanedPage(tenant,cursor,limit);
        if(page.isEmpty() && cursor!=null) {
            cursor=null;
            page=catalog.cleanedPage(tenant,null,limit);
        }
        if(page.size()>limit || page.stream().anyMatch(e->!tenant.equals(e.tenant())))
            throw new StorageException("Invalid cleaned generation page");
        int completed=0, failed=0;
        for(var entry:page) {
            ownership.ensureHeld();
            cursor=entry.blobId();
            try {
                blobs.delete(entry.blobId());
                ownership.ensureHeld();
                completed++;
            } catch(IOException e) {
                ownership.ensureHeld();
                failed++;
                System.getLogger(getClass().getName()).log(System.Logger.Level.WARNING,
                        "Remote reconciliation delete failed (details suppressed)");
            }
        }
        return new GarbageCollector.Batch(completed,0,failed);
    }
}
