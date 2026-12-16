package dk.dc.riddler.postgres;

import dk.dc.riddler.core.*;
import dk.dc.riddler.core.cas.*;
import dk.dc.riddler.core.processing.*;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class TransactionalProcessingPublicationTest {
    private static CandidateUpload upload(TenantId tenant){
        return new CandidateUpload(tenant,UUID.randomUUID(),UUID.randomUUID(),BlobId.random(),
                "example","text/plain",Instant.now());
    }
    private static BlobDescriptor descriptor(CandidateUpload upload){
        return new BlobDescriptor(upload.candidateId(),3,"a".repeat(64));
    }

    @Test void newAndDeduplicatedPublicationsCreateJobsAndRollbackTogether() throws Exception{
        try(var db=new PostgreSQLContainer<>("postgres:17")){
            db.start();
            var source=new PGSimpleDataSource();
            source.setURL(db.getJdbcUrl());source.setUser(db.getUsername());source.setPassword(db.getPassword());
            var tenant=new TenantId(UUID.randomUUID());
            var a=upload(tenant);var b=upload(tenant);var failed=upload(tenant);
            var jobs=new PostgresProcessingJobRepository(source);
            var policy=Map.of("scanner","v1","extractor","v2");
            try(var cas=new PostgresSharedContentRepository(db.getJdbcUrl(),db.getUsername(),db.getPassword(),CasTelemetry.NONE,policy)){
                cas.reserve(a);cas.reserve(b);
                assertTrue(jobs.list(tenant,a.fileId(),10,0).isEmpty());
                assertInstanceOf(PublicationResult.Published.class,cas.publishNew(tenant,a.operationId(),descriptor(a)));
                assertInstanceOf(PublicationResult.Retry.class,cas.publishNew(tenant,b.operationId(),descriptor(b)));
                assertTrue(jobs.list(tenant,b.fileId(),10,0).isEmpty());
                var winner=cas.active(ContentKey.from(tenant,descriptor(a))).orElseThrow();
                assertInstanceOf(PublicationResult.Published.class,cas.attachVerified(tenant,b.operationId(),descriptor(b),winner));
                assertEquals(2,jobs.list(tenant,a.fileId(),10,0).size());
                assertEquals(2,jobs.list(tenant,b.fileId(),10,0).size());
                assertTrue(cas.publication(tenant,a.operationId()).isPresent());
                assertEquals(2,jobs.list(tenant,a.fileId(),10,0).size());
                // Force enqueue failure in the actual publication transaction.
                try(var c=source.getConnection();var s=c.createStatement()){
                    s.execute("ALTER TABLE riddler_processing_job ADD CONSTRAINT test_reject_file CHECK (file_id <> '"+failed.fileId()+"'::uuid)");
                }
                cas.reserve(failed);
                assertThrows(StorageException.class,()->cas.attachVerified(tenant,failed.operationId(),descriptor(failed),winner));
                assertTrue(cas.pending(tenant,failed.operationId()).isPresent());
                assertTrue(cas.publication(tenant,failed.operationId()).isEmpty());
                assertTrue(cas.find(tenant,failed.fileId()).isEmpty());
                assertTrue(jobs.list(tenant,failed.fileId(),10,0).isEmpty());
                assertTrue(cas.detach(tenant,a.fileId()));
                assertTrue(jobs.list(tenant,a.fileId(),10,0).isEmpty());
                assertEquals(2,jobs.list(tenant,b.fileId(),10,0).size());
            }
            // Existing constructor stays disabled, and restarting does not backfill.
            try(var cas=new PostgresSharedContentRepository(db.getJdbcUrl(),db.getUsername(),db.getPassword())){
                var disabled=upload(tenant);
                cas.reserve(disabled);
                var winner=cas.active(ContentKey.from(tenant,descriptor(disabled))).orElseThrow();
                cas.attachVerified(tenant,disabled.operationId(),descriptor(disabled),winner);
                assertTrue(jobs.list(tenant,disabled.fileId(),10,0).isEmpty());
                assertEquals(2,jobs.list(tenant,b.fileId(),10,0).size());
            }
        }
    }
}
