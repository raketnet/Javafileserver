package dk.dc.riddler.service;

import dk.dc.riddler.core.*;
import dk.dc.riddler.core.cas.*;
import java.io.*;
import java.util.*;

/** Physical cleanup; caller holds the same coordinator monitor as publication. */
final class CleanupProcessor {
    private final TenantId tenant;
    private final SharedContentRepository repository;
    private final BlobStore blobs;
    private final ReaderLeaseManager readers;
    private final UploadPublication.OwnershipCheck ownership;
    private BlobId cleanupCursor;

    CleanupProcessor(TenantId tenant,SharedContentRepository repository,BlobStore blobs,
                     ReaderLeaseManager readers,UploadPublication.OwnershipCheck ownership) {
        this.tenant=tenant; this.repository=repository; this.blobs=blobs;
        this.readers=readers; this.ownership=ownership;
    }

    /** Retired generations are never reattached. Cleanup can be repeated after failure. */
    void retry() throws IOException {
        ownership.check();
        BlobId cursor=null;
        while(true) {
            ownership.check();
            var page=repository.cleanupPage(tenant,cursor,256);
            if(page.isEmpty()) return;
            for(var cleanup:page) {
            cursor=cleanup.blobId();
            if (!tenant.equals(cleanup.tenant())) throw new StorageException("Unexpected cleanup tenant");
            if (readers.containsKey(cleanup.blobId())) continue;
            ownership.check();
            blobs.delete(cleanup.blobId());
            ownership.check();
            repository.completeCleanup(cleanup);
            }
        }
    }

    /**
     * Process at most batchSize cleanup attempts, rotating past pinned or failed
     * entries. Both the journal query and physical work are bounded.
     */
    GarbageCollector.Batch batch(int batchSize) throws IOException {
        ownership.check();
        if (batchSize < 1) throw new IllegalArgumentException("Invalid batch size");
        var pending = repository.cleanupPage(tenant,cleanupCursor,batchSize);
        if (pending.isEmpty() && cleanupCursor != null) {
            cleanupCursor = null;
            pending = repository.cleanupPage(tenant,null,batchSize);
        }
        int completed = 0, pinned = 0, failed = 0;
        for (int i = 0; i < pending.size(); i++) {
            var cleanup = pending.get(i);
            if (!tenant.equals(cleanup.tenant())) throw new StorageException("Unexpected cleanup tenant");
            cleanupCursor = cleanup.blobId();
            if (readers.containsKey(cleanup.blobId())) {
                pinned++;
                continue;
            }
            ownership.check();
            try {
                blobs.delete(cleanup.blobId());
                ownership.check();
                repository.completeCleanup(cleanup);
                completed++;
            } catch (IOException failure) {
                // Lost ownership must abort the batch, not merely count as a retry.
                ownership.check();
                failed++;
                System.getLogger(getClass().getName()).log(System.Logger.Level.WARNING,
                        "CAS cleanup failed for physical generation " + cleanup.blobId(), failure);
            }
        }
        return new GarbageCollector.Batch(completed,pinned,failed);
    }

}
