package dk.dc.riddler.service;

import dk.dc.riddler.core.*;
import dk.dc.riddler.core.cas.*;
import java.io.*;
import java.util.*;

/** Upload state machine; candidate streaming is outside the publication monitor. */
final class UploadPublication {
    @FunctionalInterface interface OwnershipCheck { void check() throws IOException; }
    private final TenantId tenant;
    private final SharedContentRepository repository;
    private final BlobStore blobs;
    private final UploadPolicy policy;
    private final ContentVerifier verifier;
    private final ReaderLeaseManager readers;
    private final OwnershipCheck ownership;

    UploadPublication(TenantId tenant,SharedContentRepository repository,BlobStore blobs,
                      UploadPolicy policy,ContentVerifier verifier,ReaderLeaseManager readers,OwnershipCheck ownership) {
        this.tenant=tenant; this.repository=repository; this.blobs=blobs;
        this.policy=policy; this.verifier=verifier; this.readers=readers; this.ownership=ownership;
    }

    FileRecord publish(CandidateUpload upload, InputStream input, FileRecord expected, Object monitor) throws IOException {
        // Unknown reservation outcomes are recovered on exclusive restart.
        ownership.check();
        repository.reserve(upload);
        try {
            var candidate = blobs.put(upload.candidateId(), policy.limit(input));
            if (!upload.candidateId().equals(candidate.id())) {
                throw new StorageException("Blob store returned a different candidate identity");
            }
            if (expected != null && (candidate.size()!=expected.size()
                    || !candidate.checksum().equals(expected.checksum())))
                throw new StorageException("Source content does not match recorded integrity metadata");
            var key = ContentKey.from(tenant,candidate);
            for (int attempt=0; attempt<8; attempt++) {
                BlobReference winner;
                InputStream pinned;
                synchronized(monitor) {
                    ownership.check();
                    var current=repository.active(key);
                    if(current.isEmpty()) {
                        var result=repository.publishNew(tenant,upload.operationId(),candidate);
                        if(result instanceof PublicationResult.Published published)
                            return published.metadata().toFileRecord();
                        continue;
                    }
                    winner=current.get();
                    // Acquire the physical lease atomically with observing the active generation.
                    pinned=readers.open(blobs,winner.blob().id());
                }
                // No coordinator monitor or database transaction across byte comparison.
                try(pinned) {
                    verifier.verifyEqual(candidate,winner,pinned);
                    synchronized(monitor) {
                        ownership.check();
                        // Repository checks that this exact generation is still active.
                        var result=repository.attachVerified(tenant,upload.operationId(),candidate,winner);
                        if(result instanceof PublicationResult.Published published)
                            return published.metadata().toFileRecord();
                    }
                }
            }
            throw new StorageException("Content catalog changed repeatedly");
        } catch (IOException | RuntimeException failure) {
            try {
                ownership.check();
                // Conditional abandon is harmless if publication actually committed.
                repository.abandon(tenant, upload.operationId());
            } catch (IOException | RuntimeException compensation) {
                failure.addSuppressed(compensation);
            }
            throw failure;
        }
    }

}
