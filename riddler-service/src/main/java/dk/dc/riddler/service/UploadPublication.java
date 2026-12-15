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
    private final CasTelemetry telemetry;

    UploadPublication(TenantId tenant,SharedContentRepository repository,BlobStore blobs,
                      UploadPolicy policy,ContentVerifier verifier,ReaderLeaseManager readers,OwnershipCheck ownership,CasTelemetry telemetry) {
        this.tenant=tenant; this.repository=repository; this.blobs=blobs;
        this.policy=policy; this.verifier=verifier; this.readers=readers; this.ownership=ownership; this.telemetry=Objects.requireNonNull(telemetry);
    }

    FileRecord publish(CandidateUpload upload, InputStream input, FileRecord expected, Object monitor) throws IOException {
        // Unknown reservation outcomes are recovered on exclusive restart.
        ownership.check();
        repository.reserve(upload);
        try {
            var candidate = timed(CasTelemetry.Stage.CANDIDATE_WRITE,()->blobs.put(upload.candidateId(), policy.limit(input)));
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
                        long publicationStart=System.nanoTime();
                        var result=repository.publishNew(tenant,upload.operationId(),candidate);
                        if(result instanceof PublicationResult.Published published) {
                            CasTelemetry.report(telemetry,CasTelemetry.Stage.PUBLISH_NEW,CasTelemetry.Outcome.SUCCESS,publicationStart);
                            return published.metadata().toFileRecord();
                        }
                        continue;
                    }
                    winner=current.get();
                    // Acquire the physical lease atomically with observing the active generation.
                    pinned=readers.open(blobs,winner.blob().id());
                }
                // No coordinator monitor or database transaction across byte comparison.
                try(pinned) {
                    timed(CasTelemetry.Stage.COMPARE,()->{ verifier.verifyEqual(candidate,winner,pinned); return null; });
                    synchronized(monitor) {
                        ownership.check();
                        // Repository checks that this exact generation is still active.
                        long publicationStart=System.nanoTime();
                        var result=repository.attachVerified(tenant,upload.operationId(),candidate,winner);
                        if(result instanceof PublicationResult.Published published) {
                            CasTelemetry.report(telemetry,CasTelemetry.Stage.ATTACH,CasTelemetry.Outcome.SUCCESS,publicationStart);
                            return published.metadata().toFileRecord();
                        }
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

    @FunctionalInterface private interface Work<T> { T run() throws IOException; }
    private <T> T timed(CasTelemetry.Stage stage,Work<T> work) throws IOException {
        long start=System.nanoTime();
        var outcome=CasTelemetry.Outcome.FAILURE;
        try {
            T result=work.run();
            outcome=CasTelemetry.Outcome.SUCCESS;
            return result;
        } finally { CasTelemetry.report(telemetry,stage,outcome,start); }
    }
}
