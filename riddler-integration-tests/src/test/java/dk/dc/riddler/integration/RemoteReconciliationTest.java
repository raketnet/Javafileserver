package dk.dc.riddler.integration;

import dk.dc.riddler.core.*;
import dk.dc.riddler.core.cas.*;
import dk.dc.riddler.filesystem.*;
import dk.dc.riddler.postgres.PostgresSharedContentRepository;
import dk.dc.riddler.service.RemoteReconciliation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.testcontainers.containers.PostgreSQLContainer;
import java.io.*;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class RemoteReconciliationTest {
    @TempDir Path root;

    @Test void repeatsCleanedSweepAcrossRestartAndPreservesLiveAndForeignGenerations() throws Exception {
        try(var db=new PostgreSQLContainer<>("postgres:17")) {
            db.start();
            try(var owner=FilesystemStorageOwnership.acquire(root);
                var repo=new PostgresSharedContentRepository(db.getJdbcUrl(),db.getUsername(),db.getPassword());
                var blobs=new FilesystemBlobStore(root,16)) {
                var tenant=new TenantId(UUID.randomUUID());
                var foreign=new TenantId(UUID.randomUUID());
                var first=reserve(repo,tenant,1);
                var second=reserve(repo,tenant,2);
                var pending=reserve(repo,tenant,3);
                var live=reserve(repo,tenant,4);
                var other=reserve(repo,foreign,5);
                for(var entry:java.util.List.of(first,second,other)) {
                    repo.abandon(entry.tenant(),entry.operationId());
                    repo.completeCleanup(new BlobCleanup(entry.tenant(),entry.candidateId()));
                }
                var descriptor=blobs.put(live.candidateId(),new ByteArrayInputStream(new byte[]{4}));
                repo.publishNew(tenant,live.operationId(),descriptor);
                for(var entry:java.util.List.of(second,pending,other))
                    blobs.put(entry.candidateId(),new ByteArrayInputStream(new byte[]{1}));

                var sweep=new RemoteReconciliation(tenant,repo,blobs,owner);
                assertEquals(1,sweep.batch(1).completed()); // first absent
                blobs.put(first.candidateId(),new ByteArrayInputStream(new byte[]{9})); // delayed completion
                assertEquals(1,sweep.batch(1).completed()); // second removed
                assertTrue(blobs.find(first.candidateId()).isPresent());
                assertEquals(1,sweep.batch(1).completed()); // cursor wraps
                assertTrue(blobs.find(first.candidateId()).isEmpty());
                assertTrue(blobs.find(second.candidateId()).isEmpty());

                blobs.put(first.candidateId(),new ByteArrayInputStream(new byte[]{9}));
                var restarted=new RemoteReconciliation(tenant,repo,blobs,owner);
                assertEquals(1,restarted.batch(1).completed());
                assertTrue(blobs.find(first.candidateId()).isEmpty());
                for(var entry:java.util.List.of(pending,live,other))
                    assertTrue(blobs.find(entry.candidateId()).isPresent());
            }
        }
    }

    private static CandidateUpload reserve(PostgresSharedContentRepository repo,TenantId tenant,long id)
            throws IOException {
        var entry=new CandidateUpload(tenant,UUID.randomUUID(),UUID.randomUUID(),new BlobId(new UUID(0,id)),
                "test","application/octet-stream",Instant.now());
        repo.reserve(entry);
        return entry;
    }
}
