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
    @Test void concurrentPublicationArbitratesAcrossConnections() throws Exception {
        var a=upload(tenant); var b=upload(tenant);
        try(var first=repo(); var second=repo();
            var executor=java.util.concurrent.Executors.newFixedThreadPool(2)) {
            first.reserve(a); second.reserve(b);
            var gate=new java.util.concurrent.CyclicBarrier(2);
            var x=executor.submit(()-> {
                gate.await(10,java.util.concurrent.TimeUnit.SECONDS);
                return first.publishNew(tenant,a.operationId(),descriptor(a));
            });
            var y=executor.submit(()-> {
                gate.await(10,java.util.concurrent.TimeUnit.SECONDS);
                return second.publishNew(tenant,b.operationId(),descriptor(b));
            });
            var rx=x.get(30,java.util.concurrent.TimeUnit.SECONDS);
            var ry=y.get(30,java.util.concurrent.TimeUnit.SECONDS);
            assertNotEquals(rx.getClass(),ry.getClass());
            var loser=rx instanceof PublicationResult.Retry ? a : b;
            var winner=first.active(ContentKey.from(tenant,descriptor(a))).orElseThrow();
            assertInstanceOf(PublicationResult.Published.class,
                    second.attachVerified(tenant,loser.operationId(),descriptor(loser),winner));
            assertEquals(2,first.list(tenant,10,0).size());
            assertEquals(1,first.pendingCleanups(tenant).size());
        }
    }

    @Test void concurrentLastDetachAndAttachPreserveCatalogInvariant() throws Exception {
        var a=upload(tenant);var b=upload(tenant);
        try(var first=repo();var second=repo();
            var executor=java.util.concurrent.Executors.newFixedThreadPool(2)) {
            first.reserve(a);first.reserve(b);
            first.publishNew(tenant,a.operationId(),descriptor(a));
            var key=ContentKey.from(tenant,descriptor(a));
            var old=first.active(key).orElseThrow();
            var gate=new java.util.concurrent.CyclicBarrier(2);
            var x=executor.submit(()-> {
                gate.await(10,java.util.concurrent.TimeUnit.SECONDS);
                return first.detach(tenant,a.fileId());
            });
            var y=executor.submit(()-> {
                gate.await(10,java.util.concurrent.TimeUnit.SECONDS);
                return second.attachVerified(tenant,b.operationId(),descriptor(b),old);
            });
            assertTrue(x.get(30,java.util.concurrent.TimeUnit.SECONDS));
            var result=y.get(30,java.util.concurrent.TimeUnit.SECONDS);
            if(result instanceof PublicationResult.Retry) {
                assertTrue(first.active(key).isEmpty());
                assertInstanceOf(PublicationResult.Published.class,
                        second.publishNew(tenant,b.operationId(),descriptor(b)));
            }
            var live=first.find(tenant,b.fileId()).orElseThrow();
            assertEquals(live.reference(),first.active(key).orElseThrow());
            assertTrue(first.find(tenant,a.fileId()).isEmpty());
            assertEquals(1,first.pendingCleanups(tenant).size());
            assertNotEquals(live.reference().blob().id(),first.pendingCleanups(tenant).getFirst().blobId());
        }
    }

    @Test void cleanupKeysetAdvancesPastRemovedCursorAndIsTenantScoped() throws Exception {
        try(var r=repo()) {
            for(int i=1;i<=3;i++) {
                var u=new CandidateUpload(tenant,UUID.randomUUID(),UUID.randomUUID(),
                        new BlobId(new UUID(0,i)),"test","text/plain",Instant.now());
                r.reserve(u); r.abandon(tenant,u.operationId());
            }
            var foreign=upload(new TenantId(UUID.randomUUID()));
            r.reserve(foreign); r.abandon(foreign.tenant(),foreign.operationId());
            var first=r.cleanupPage(tenant,null,1);
            assertEquals(1,first.size());
            assertEquals(new BlobId(new UUID(0,1)),first.getFirst().blobId());
            r.completeCleanup(first.getFirst());
            var next=r.cleanupPage(tenant,first.getFirst().blobId(),1);
            assertEquals(new BlobId(new UUID(0,2)),next.getFirst().blobId());
            assertEquals(new BlobId(new UUID(0,3)),r.cleanupPage(tenant,next.getFirst().blobId(),1).getFirst().blobId());
            assertTrue(r.cleanupPage(tenant,new BlobId(new UUID(0,3)),1).isEmpty());
            assertThrows(IllegalArgumentException.class,()->r.cleanupPage(tenant,null,0));
        }
    }

    @Test void visibleCursorPagesPreserveOrderingAndTenantIsolation() throws Exception {
        var time=Instant.parse("2026-01-01T00:00:00Z");
        try(var r=repo()) {
            for(int i=1;i<=7;i++) {
                var u=new CandidateUpload(tenant,UUID.randomUUID(),new UUID(i==6?Long.MIN_VALUE:0,i),
                        BlobId.random(),"test","text/plain",time.plusSeconds(i==7?1:0));
                r.reserve(u);
                var d=new BlobDescriptor(u.candidateId(),3,String.format("%064x",i));
                assertInstanceOf(PublicationResult.Published.class,r.publishNew(tenant,u.operationId(),d));
            }
            var foreign=upload(new TenantId(UUID.randomUUID()));
            r.reserve(foreign);r.publishNew(foreign.tenant(),foreign.operationId(),descriptor(foreign));
            var expected=r.list(tenant,20,0);
            assertEquals(7,expected.size());
            var page=r.listAfter(tenant,null,2);
            assertEquals(expected.subList(0,2),page);
            var last=page.getLast().toFileRecord();
            var cursor=new FileCursor(last.createdAt(),last.id());
            assertTrue(r.detach(tenant,last.id()));
            var actual=new java.util.ArrayList<SharedFileMetadata>();
            while(true) {
                page=r.listAfter(tenant,cursor,2);
                if(page.isEmpty())break;
                actual.addAll(page);
                last=page.getLast().toFileRecord();
                cursor=new FileCursor(last.createdAt(),last.id());
                assertTrue(actual.size()<=7);
            }
            assertEquals(expected.subList(2,7),actual);
            assertTrue(r.listAfter(new TenantId(UUID.randomUUID()),null,2).isEmpty());
            assertThrows(IllegalArgumentException.class,()->r.listAfter(tenant,null,0));
            assertThrows(IllegalArgumentException.class,()->r.listAfter(tenant,null,10001));
        }
    }

    @Test void catalogReportsPoolAcquisitionSeparatelyFromLockWait() throws Exception {
        var stages=new java.util.concurrent.ConcurrentLinkedQueue<CasTelemetry.Stage>();
        try(var r=new PostgresSharedContentRepository(db.getJdbcUrl(),db.getUsername(),db.getPassword(),
                (stage,outcome,nanos)-> {
                    if(outcome==CasTelemetry.Outcome.SUCCESS)stages.add(stage);
                })) {
            var u=upload(tenant);
            r.reserve(u);
            r.publishNew(tenant,u.operationId(),descriptor(u));
            assertTrue(r.find(tenant,u.fileId()).isPresent());
            assertEquals(3,java.util.Collections.frequency(stages,CasTelemetry.Stage.DB_POOL_WAIT));
            assertEquals(2,java.util.Collections.frequency(stages,CasTelemetry.Stage.DB_LOCK_WAIT));
            assertEquals(2,java.util.Collections.frequency(stages,CasTelemetry.Stage.DB_MUTATE));
            assertEquals(1,java.util.Collections.frequency(stages,CasTelemetry.Stage.DB_READ));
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
