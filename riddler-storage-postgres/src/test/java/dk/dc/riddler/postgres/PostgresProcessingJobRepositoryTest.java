package dk.dc.riddler.postgres;

import dk.dc.riddler.core.*;
import dk.dc.riddler.core.cas.*;
import dk.dc.riddler.core.processing.*;
import org.postgresql.ds.PGSimpleDataSource;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

class PostgresProcessingJobRepositoryTest {
    @Test void claimsRecoverAndFenceAgainstDeletion() throws Exception {
        try(var db=new PostgreSQLContainer<>("postgres:17")){
            db.start();
            var source=new PGSimpleDataSource();
            source.setURL(db.getJdbcUrl());
            source.setUser(db.getUsername());
            source.setPassword(db.getPassword());
            var tenant=new TenantId(UUID.randomUUID());
            var upload=new CandidateUpload(tenant,UUID.randomUUID(),UUID.randomUUID(),BlobId.random(),
                    "test","text/plain",Instant.now());
            try(var cas=new PostgresSharedContentRepository(db.getJdbcUrl(),db.getUsername(),db.getPassword())){
                cas.reserve(upload);
                cas.publishNew(tenant,upload.operationId(),new BlobDescriptor(upload.candidateId(),3,"a".repeat(64)));
                // Fixture only; production enqueue must be part of CAS publication.
                try(var c=source.getConnection();var s=c.prepareStatement("""
                    INSERT INTO riddler_processing_job(tenant_id,file_id,processor_id,revision,status,next_attempt_at)
                    VALUES (?,?,'scanner','v1','PENDING',clock_timestamp()+interval '1 second')
                    """)){
                    s.setObject(1,tenant.value());s.setObject(2,upload.fileId());s.executeUpdate();
                }
                var jobs=new PostgresProcessingJobRepository(source);
                Thread.sleep(1100);
                assertTrue(jobs.claim(new TenantId(UUID.randomUUID()),"scanner","v1",1,3,Duration.ofMinutes(1)).isEmpty());
                assertTrue(jobs.claim(tenant,"scanner","v2",1,3,Duration.ofMinutes(1)).isEmpty());
                ProcessingClaim first;
                try(var workers=Executors.newFixedThreadPool(2)){
                    var barrier=new CyclicBarrier(2);
                    Callable<List<ProcessingClaim>> task=()->{
                        barrier.await(10,TimeUnit.SECONDS);
                        return jobs.claim(tenant,"scanner","v1",1,3,Duration.ofMinutes(1));
                    };
                    var a=workers.submit(task);var b=workers.submit(task);
                    var claims=new ArrayList<>(a.get(20,TimeUnit.SECONDS));claims.addAll(b.get(20,TimeUnit.SECONDS));
                    assertEquals(1,claims.size());first=claims.getFirst();
                }
                assertEquals(1,first.attempt());
                assertTrue(jobs.fail(first,3,Duration.ZERO));
                assertFalse(jobs.fail(first,3,Duration.ZERO));
                var second=new PostgresProcessingJobRepository(source)
                        .claim(tenant,"scanner","v1",1,3,Duration.ofMinutes(1)).getFirst();
                assertEquals(2,second.attempt());assertNotEquals(first.attemptId(),second.attemptId());
                // Force expiry with database time, preserving the schema's history invariant.
                try(var c=source.getConnection();var s=c.prepareStatement("""
                    UPDATE riddler_processing_job SET lease_until=clock_timestamp()-interval '1 millisecond',
                    updated_at=created_at WHERE attempt_id=?
                    """)){
                    s.setObject(1,second.attemptId());assertEquals(1,s.executeUpdate());
                }
                var result=new ProcessingResult(second.jobId(),"test-1",Instant.now(),
                        ProcessingResult.Verdict.INCONCLUSIVE,Map.of("message","quote \" and newline\n"));
                assertFalse(jobs.complete(second,result));
                var third=jobs.claim(tenant,"scanner","v1",1,3,Duration.ofMinutes(1)).getFirst();
                assertEquals(3,third.attempt());assertFalse(jobs.complete(first,result));
                assertTrue(jobs.complete(third,result));
                assertEquals(result.attributes(),jobs.result(third.jobId()).orElseThrow().attributes());
                assertEquals(ProcessingStatus.COMPLETED,jobs.list(tenant,upload.fileId(),10,0).getFirst().status());
                assertTrue(cas.detach(tenant,upload.fileId()));
                assertTrue(jobs.result(third.jobId()).isEmpty());
                assertTrue(jobs.list(tenant,upload.fileId(),10,0).isEmpty());
                assertFalse(jobs.complete(third,result));
            }
        }
    }
}
