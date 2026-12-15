package dk.dc.riddler.postgres;

import dk.dc.riddler.core.*;
import dk.dc.riddler.core.cas.*;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
class PostgresSharedContentRepositoryTest {
    @Container final PostgreSQLContainer<?> db = new PostgreSQLContainer<>("postgres:17");
    private final TenantId tenant = new TenantId(UUID.randomUUID());
    private PostgresSharedContentRepository repo() {
        return new PostgresSharedContentRepository(db.getJdbcUrl(),db.getUsername(),db.getPassword());
    }
    private CandidateUpload upload(TenantId t) {
        return new CandidateUpload(t,UUID.randomUUID(),UUID.randomUUID(),BlobId.random(),
                "test","text/plain",Instant.now().truncatedTo(ChronoUnit.MICROS));
    }
    private BlobDescriptor descriptor(CandidateUpload u) {
        return new BlobDescriptor(u.candidateId(),3,"a".repeat(64));
    }
    @Test void sharedReferenceLifecycleAndReceiptSurviveRestart() throws Exception {
        var a=upload(tenant); var b=upload(tenant);
        var key=ContentKey.from(tenant,descriptor(a));
        try(var r=repo()) {
            r.reserve(a); r.reserve(b);
            assertInstanceOf(PublicationResult.Published.class,r.publishNew(tenant,a.operationId(),descriptor(a)));
            assertInstanceOf(PublicationResult.Retry.class,r.publishNew(tenant,b.operationId(),descriptor(b)));
            var winner=r.active(key).orElseThrow();
            assertInstanceOf(PublicationResult.Published.class,r.attachVerified(tenant,b.operationId(),descriptor(b),winner));
            assertEquals(2,r.list(tenant,10,0).size());
            assertEquals(1,r.pendingCleanups(tenant).size());
            assertTrue(r.detach(tenant,a.fileId()));
            assertTrue(r.active(key).isPresent());
            assertThrows(StorageException.class,()->r.completeCleanup(new BlobCleanup(tenant,a.candidateId())));
        }
        try(var r=repo()) {
            assertTrue(r.detach(tenant,b.fileId()));
            assertTrue(r.active(key).isEmpty());
            assertEquals(2,r.pendingCleanups(tenant).size());
            for(var cleanup:r.pendingCleanups(tenant)) {
                r.completeCleanup(cleanup); r.completeCleanup(cleanup);
            }
            assertTrue(r.pendingCleanups(tenant).isEmpty());
            assertTrue(r.publication(tenant,a.operationId()).isPresent());
            assertTrue(r.find(tenant,a.fileId()).isEmpty());
            assertThrows(StorageException.class,()->r.reserve(a));
            var replacement=upload(tenant);
            r.reserve(replacement);
            assertInstanceOf(PublicationResult.Published.class,r.publishNew(tenant,replacement.operationId(),descriptor(replacement)));
            assertEquals(replacement.candidateId(),r.active(key).orElseThrow().blob().id());
        }
    }
    @Test void staleGenerationAndTenantIsolation() throws Exception {
        var a=upload(tenant); var b=upload(tenant); var other=upload(new TenantId(UUID.randomUUID()));
        try(var r=repo()) {
            r.reserve(a);r.reserve(b);r.reserve(other);
            r.publishNew(tenant,a.operationId(),descriptor(a));
            var old=r.active(ContentKey.from(tenant,descriptor(a))).orElseThrow();
            r.detach(tenant,a.fileId());
            assertInstanceOf(PublicationResult.Retry.class,r.attachVerified(tenant,b.operationId(),descriptor(b),old));
            assertTrue(r.pending(tenant,b.operationId()).isPresent());
            assertThrows(StorageException.class,()->r.attachVerified(other.tenant(),other.operationId(),descriptor(other),old));
            r.publishNew(other.tenant(),other.operationId(),descriptor(other));
            r.publishNew(tenant,b.operationId(),descriptor(b));
            assertEquals(1,r.list(tenant,10,0).size());
            assertTrue(r.find(tenant,other.fileId()).isEmpty());
            assertThrows(StorageException.class,()->r.completeCleanup(new BlobCleanup(other.tenant(),a.candidateId())));
        }
    }
    @Test void reservationRollbackAndConditionalAbandon() throws Exception {
        var a=upload(tenant);
        try(var r=repo()) {
            r.reserve(a);
            var duplicate=new CandidateUpload(tenant,a.operationId(),UUID.randomUUID(),BlobId.random(),
                    a.name(),a.contentType(),a.createdAt());
            assertThrows(StorageException.class,()->r.reserve(duplicate));
            var valid=new CandidateUpload(tenant,UUID.randomUUID(),duplicate.fileId(),duplicate.candidateId(),
                    a.name(),a.contentType(),a.createdAt());
            r.reserve(valid);
            r.abandon(tenant,a.operationId());r.abandon(tenant,a.operationId());
            assertTrue(r.pending(tenant,a.operationId()).isEmpty());
            assertThrows(StorageException.class,()->r.publishNew(tenant,a.operationId(),descriptor(a)));
            r.publishNew(tenant,valid.operationId(),descriptor(valid));
            r.abandon(tenant,valid.operationId());
            assertTrue(r.find(tenant,valid.fileId()).isPresent());
            assertEquals(1,r.pendingCleanups(tenant).size());
        }
    }
}
