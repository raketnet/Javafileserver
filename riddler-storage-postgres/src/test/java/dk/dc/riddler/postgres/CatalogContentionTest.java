package dk.dc.riddler.postgres;

import dk.dc.riddler.core.*;
import dk.dc.riddler.core.cas.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import static org.junit.jupiter.api.Assertions.*;

/** Isolate catalog contention from HTTP, physical blobs and coordinator locking. */
@Testcontainers
@EnabledIfSystemProperty(named="riddler.catalog.contention",matches="true")
class CatalogContentionTest {
    @Container final PostgreSQLContainer<?> db=new PostgreSQLContainer<>("postgres:17");

    @Test void measureConcurrentReservationsAndAbandons() throws Exception {
        for(int trial=1;trial<=3;trial++) {
        var levels=new ArrayList<>(List.of(1,2,4,6,8,10,20,40));
        Collections.shuffle(levels,new Random(42L+trial));
        for(int workers:levels) {
            var samples=new EnumMap<CasTelemetry.Stage,ConcurrentLinkedQueue<Long>>(CasTelemetry.Stage.class);
            for(var stage:CasTelemetry.Stage.values()) samples.put(stage,new ConcurrentLinkedQueue<>());
            var failures=new java.util.concurrent.atomic.AtomicInteger();
            var tenant=new TenantId(UUID.randomUUID());
            try(var repo=new PostgresSharedContentRepository(db.getJdbcUrl(),db.getUsername(),db.getPassword(),
                    (stage,outcome,nanos)->{
                        if(outcome==CasTelemetry.Outcome.SUCCESS) samples.get(stage).add(nanos);
                        else failures.incrementAndGet();
                    });var executor=Executors.newFixedThreadPool(workers)) {
                // Allow Hikari's default minimum-idle population to complete.
                // No other client is connected to this disposable database.
                awaitPoolPopulation();
                // Warm the database with an untimed mutation pair.
                var warm=fixture(tenant);
                repo.reserve(warm);repo.abandon(tenant,warm.operationId());
                // No physical blob exists in this catalog-only fixture.
                repo.completeCleanup(new BlobCleanup(tenant,warm.candidateId()));
                assertTrue(repo.pendingCleanups(tenant).isEmpty());
                assertTrue(repo.pendingUploads(tenant).isEmpty());
                samples.values().forEach(Queue::clear);
                // Optional fair admission gate before checkout, only in this experiment.
                var admission=new Semaphore(Integer.getInteger("riddler.catalog.admission",workers),true);
                var admissionSamples=new ConcurrentLinkedQueue<Long>();
                var endToEndSamples=new ConcurrentLinkedQueue<Long>();
                var ready=new CountDownLatch(workers);
                var start=new CountDownLatch(1);
                var futures=new ArrayList<Future<?>>();
                for(int i=0;i<workers;i++) futures.add(executor.submit(()->{
                    ready.countDown();
                    if(!start.await(30,TimeUnit.SECONDS))throw new IllegalStateException("Start timeout");
                    for(int j=0;j<50;j++) {
                        var u=fixture(tenant);
                        for(int operation=0;operation<2;operation++) {
                            long beginOperation=System.nanoTime();
                            admission.acquire();
                            admissionSamples.add(System.nanoTime()-beginOperation);
                            try {
                                if(operation==0)repo.reserve(u);else repo.abandon(tenant,u.operationId());
                            } finally {
                                admission.release();
                                endToEndSamples.add(System.nanoTime()-beginOperation);
                            }
                        }
                    }
                    return null;
                }));
                assertTrue(ready.await(30,TimeUnit.SECONDS));
                long begin=System.nanoTime();start.countDown();
                for(var future:futures)future.get(120,TimeUnit.SECONDS);
                long elapsed=System.nanoTime()-begin;
                int expected=workers*100;
                assertEquals(0,failures.get());
                for(var stage:List.of(CasTelemetry.Stage.DB_POOL_WAIT,CasTelemetry.Stage.DB_LOCK_WAIT,CasTelemetry.Stage.DB_MUTATE)) {
                    var values=samples.get(stage).stream().mapToLong(Long::longValue).sorted().toArray();
                    assertEquals(expected,values.length);
                    System.out.printf(Locale.ROOT,"CONTENTION,%d,%d,%s,%d,%.6f,%.6f,%.6f,%.6f,%.3f%n",
                            trial,workers,stage,expected,percentile(values,.50),percentile(values,.95),
                            percentile(values,.99),values[values.length-1]/1e6,expected/(elapsed/1e9));
                }
                for(var entry:Map.of("ADMISSION_WAIT",admissionSamples,"END_TO_END",endToEndSamples).entrySet()) {
                    var values=entry.getValue().stream().mapToLong(Long::longValue).sorted().toArray();
                    assertEquals(expected,values.length);
                    System.out.printf(Locale.ROOT,"CONTENTION,%d,%d,%s,%d,%.6f,%.6f,%.6f,%.6f,%.3f%n",
                            trial,workers,entry.getKey(),expected,percentile(values,.50),percentile(values,.95),
                            percentile(values,.99),values[values.length-1]/1e6,expected/(elapsed/1e9));
                }
                assertTrue(repo.pendingUploads(tenant).isEmpty());
                assertEquals(workers*50,repo.pendingCleanups(tenant).size());
            }
        }
    }

    }

    private void awaitPoolPopulation() throws Exception {
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(30);
        try(var connection=java.sql.DriverManager.getConnection(db.getJdbcUrl(),db.getUsername(),db.getPassword());
            var statement=connection.prepareStatement(
                "SELECT count(*) FROM pg_stat_activity WHERE datname=current_database() AND backend_type='client backend' AND pid<>pg_backend_pid()")) {
            while(System.nanoTime()<deadline) {
                try(var result=statement.executeQuery()) {
                    result.next();
                    if(result.getInt(1)==10)return;
                }
                Thread.sleep(100);
            }
        }
        fail("Pool did not populate ten database sessions");
    }

    private static double percentile(long[] values,double p) {
        return values[(int)Math.ceil(values.length*p)-1]/1e6;
    }

    private static CandidateUpload fixture(TenantId tenant) {
        return new CandidateUpload(tenant,UUID.randomUUID(),UUID.randomUUID(),BlobId.random(),
                "benchmark","application/octet-stream",Instant.now());
    }
}
