package dk.dc.riddler.integration;

import dk.dc.riddler.composed.CasS3StorageProvider;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;
import java.net.URI;
import java.time.Duration;
import software.amazon.awssdk.auth.credentials.*;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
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
class CasS3ProcessingRuntimeTest {
    @Container final PostgreSQLContainer<?> db=new PostgreSQLContainer<>("postgres:17");
    @Container final GenericContainer<?> weed=new GenericContainer<>(DockerImageName.parse("chrislusf/seaweedfs:4.57"))
            .withCommand("server","-dir=/data","-s3","-ip=localhost","-ip.bind=0.0.0.0")
            .withExposedPorts(8333).waitingFor(Wait.forListeningPort())
            .withStartupTimeout(Duration.ofMinutes(2));
    @TempDir Path root;

    @Test void enabledProcessingExecutesPersistsAndRestarts()throws Exception{
        var tenant=new TenantId(UUID.randomUUID());
        var env=new HashMap<>(Map.of("STORAGE_PATH",root.resolve("cas").toString(),
                "DB_URL",db.getJdbcUrl(),"DB_USER",db.getUsername(),"DB_PASSWORD",db.getPassword(),
                "CAS_SINGLE_HOST","true","CAS_TENANT_ID",tenant.value().toString()));
        URI endpoint=URI.create("http://"+weed.getHost()+":"+weed.getMappedPort(8333));
        try(var client=client(endpoint)){
            client.createBucket(r->r.bucket("riddler-cas-s3"));
        }
        env.putAll(Map.of("CAS_S3_SINGLE_HOST","true","S3_ENDPOINT",endpoint.toString(),
                "S3_BUCKET","riddler-cas-s3","S3_PREFIX","blobs/","S3_ACCESS_KEY","test",
                "S3_SECRET_KEY","test","S3_ALLOW_HTTP","true"));
        var provider=new CasS3StorageProvider();
        CasS3StorageProvider.initialize(new StorageConfiguration(env));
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
        }
        try(var storage=provider.open(new StorageConfiguration(env))){
            var id=new ProcessingJobId(tenant,first,"test-count","v1");
            assertTrue(jobs.result(id).isPresent());
            assertEquals(1,jobs.list(tenant,first,10,0).getFirst().attempts());
            assertTrue(storage.delete(first));
            assertTrue(jobs.result(id).isEmpty());
            assertTrue(jobs.result(new ProcessingJobId(tenant,second,"test-count","v1")).isPresent());
            try(var in=storage.open(second)){assertArrayEquals(new byte[]{1,2,3},in.readAllBytes());}
        }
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
    private static S3Client client(URI endpoint) {
        return S3Client.builder().endpointOverride(endpoint).region(Region.US_EAST_1)
                .forcePathStyle(true)
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create("test","test")))
                .overrideConfiguration(c->c.apiCallTimeout(Duration.ofSeconds(30))
                        .apiCallAttemptTimeout(Duration.ofSeconds(10))).build();
    }
}
