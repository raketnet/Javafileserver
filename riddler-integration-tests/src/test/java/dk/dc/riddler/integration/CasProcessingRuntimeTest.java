package dk.dc.riddler.integration;

import dk.dc.riddler.composed.CasStorageProvider;
import dk.dc.riddler.core.cas.TenantId;
import dk.dc.riddler.core.processing.*;
import dk.dc.riddler.postgres.PostgresProcessingJobRepository;
import dk.dc.riddler.spi.StorageConfiguration;
import org.postgresql.ds.PGSimpleDataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import java.io.ByteArrayInputStream;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.TimeUnit;
import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
class CasProcessingRuntimeTest {
    @Container final PostgreSQLContainer<?> db=new PostgreSQLContainer<>("postgres:17");
    @TempDir Path root;

    @Test void enabledProcessingExecutesPersistsAndRestarts()throws Exception{
        var tenant=new TenantId(UUID.randomUUID());
        var env=new HashMap<>(Map.of("STORAGE_PATH",root.resolve("cas").toString(),
                "DB_URL",db.getJdbcUrl(),"DB_USER",db.getUsername(),"DB_PASSWORD",db.getPassword(),
                "CAS_SINGLE_HOST","true","CAS_TENANT_ID",tenant.value().toString()));
        var provider=new CasStorageProvider();
        CasStorageProvider.initialize(new StorageConfiguration(env));
        var source=new PGSimpleDataSource();
        source.setURL(db.getJdbcUrl());source.setUser(db.getUsername());source.setPassword(db.getPassword());
        var jobs=new PostgresProcessingJobRepository(source);
        UUID old;
        try(var storage=provider.open(new StorageConfiguration(env))){
            old=storage.save("old","text/plain",new ByteArrayInputStream(new byte[]{1,2,3})).id();
            assertTrue(jobs.list(tenant,old,10,0).isEmpty());
        }
        env.put("PROCESSING_PLUGINS","unknown:v1");
        assertThrows(IllegalArgumentException.class,()->provider.open(new StorageConfiguration(env)));
        env.put("PROCESSING_PLUGINS","test-count:v1");
        env.put("PROCESSING_PLUGIN_test-count_LABEL","fixture");
        env.put("PROCESSING_SLOTS_PER_PLUGIN","2");
        UUID first,second;
        var existingThreads=processingThreads();
        Set<Thread> ownedThreads;
        try(var storage=provider.open(new StorageConfiguration(env))){
            first=storage.save("first","text/plain",new ByteArrayInputStream(new byte[]{1,2,3})).id();
            second=storage.save("second","text/plain",new ByteArrayInputStream(new byte[]{1,2,3})).id();
            assertNotEquals(first,second);
            for(UUID file:List.of(first,second)){
                var result=await(jobs,new ProcessingJobId(tenant,file,"test-count","v1"));
                assertEquals(Map.of("bytes","3","label","fixture"),result.attributes());
                assertEquals(ProcessingResult.Verdict.NOT_APPLICABLE,result.verdict());
                assertEquals(1,jobs.list(tenant,file,10,0).getFirst().attempts());
            }
            assertTrue(jobs.list(tenant,old,10,0).isEmpty());
            assertTrue(jobs.list(new TenantId(UUID.randomUUID()),first,10,0).isEmpty());
            ownedThreads=processingThreads();
            ownedThreads.removeAll(existingThreads);
            assertEquals(2,ownedThreads.size(),"Expected two processing worker threads");
        }
        for(var thread:ownedThreads)thread.join(1000);
        assertTrue(ownedThreads.stream().noneMatch(Thread::isAlive),
                "Storage close must terminate its processing workers");
        try(var storage=provider.open(new StorageConfiguration(env))){
            var id=new ProcessingJobId(tenant,first,"test-count","v1");
            assertTrue(jobs.result(id).isPresent());
            assertEquals(1,jobs.list(tenant,first,10,0).getFirst().attempts());
            assertTrue(storage.delete(first));
            assertTrue(jobs.result(id).isEmpty());
            assertTrue(jobs.result(new ProcessingJobId(tenant,second,"test-count","v1")).isPresent());
        }
    }

    private static Set<Thread> processingThreads(){
        var threads=new HashSet<>(Thread.getAllStackTraces().keySet());
        threads.removeIf(thread->!thread.getName().startsWith("riddler-processing-"));
        return threads;
    }

    private static ProcessingResult await(PostgresProcessingJobRepository jobs,ProcessingJobId id)throws Exception{
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(20);
        do{
            var result=jobs.result(id);
            if(result.isPresent())return result.orElseThrow();
            Thread.sleep(50);
        }while(System.nanoTime()<deadline);
        throw new AssertionError("Processing result not available within test deadline");
    }
}
