package dk.dc.riddler.integration;

import dk.dc.riddler.core.*;
import dk.dc.riddler.core.cas.*;
import dk.dc.riddler.filesystem.*;
import dk.dc.riddler.postgres.PostgresSharedContentRepository;
import dk.dc.riddler.service.DeduplicationCoordinator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.testcontainers.containers.PostgreSQLContainer;
import java.nio.file.Path;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class PagedCasRecoveryTest {
    @TempDir Path root;

    @Test void recoveryCrossesPageBoundariesAndPreservesPublishedAndForeignOperations() throws Exception {
        try(var db=new PostgreSQLContainer<>("postgres:17")) {
            db.start();
            var tenant=new TenantId(UUID.randomUUID());
            var foreign=new TenantId(UUID.randomUUID());
            var owner=FilesystemStorageOwnership.acquire(root);
            var repo=new PostgresSharedContentRepository(db.getJdbcUrl(),db.getUsername(),db.getPassword());
            var blobs=new FilesystemBlobStore(root,16);
            try {
                for(int i=1;i<=270;i++) {
                    var u=new CandidateUpload(tenant,new UUID(0,i),UUID.randomUUID(),BlobId.random(),
                            "pending","text/plain",java.time.Instant.now());
                    repo.reserve(u);
                }
                var other=new CandidateUpload(foreign,UUID.randomUUID(),UUID.randomUUID(),BlobId.random(),
                        "foreign","text/plain",java.time.Instant.now());
                repo.reserve(other);
                var published=new CandidateUpload(tenant,UUID.randomUUID(),UUID.randomUUID(),BlobId.random(),
                        "live","text/plain",java.time.Instant.now());
                repo.reserve(published);
                var descriptor=blobs.put(published.candidateId(),new java.io.ByteArrayInputStream(new byte[]{1}));
                repo.publishNew(tenant,published.operationId(),descriptor);
                var first=repo.pendingPage(tenant,null,256);
                assertEquals(256,first.size());
                assertEquals(14,repo.pendingPage(tenant,first.getLast().operationId(),256).size());
                assertThrows(IllegalArgumentException.class,()->repo.pendingPage(tenant,null,0));
                try(var c=DeduplicationCoordinator.recoverAndOpen(tenant,repo,blobs,owner,16)) {
                    assertTrue(repo.pendingPage(tenant,null,1).isEmpty());
                    assertTrue(repo.cleanupPage(tenant,null,1).isEmpty());
                    assertTrue(repo.pending(foreign,other.operationId()).isPresent());
                    assertEquals(1,c.list(10,0).size());
                    try(var in=c.open(published.fileId())) { assertEquals(1,in.read()); }
                }
            } finally {
                // Adapters and ownership have idempotent close on successful recovery.
                try { blobs.close(); } finally { try { repo.close(); } finally { owner.close(); } }
            }
        }
    }
}
