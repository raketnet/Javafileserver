package dk.dc.riddler.integration;

import dk.dc.riddler.composed.CasS3StorageProvider;
import dk.dc.riddler.composed.CasStorageProvider;
import dk.dc.riddler.spi.StorageConfiguration;
import dk.dc.riddler.spi.StorageRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;
import software.amazon.awssdk.auth.credentials.*;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import java.io.*;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class CasS3ProviderTest {
    @TempDir Path root;

    @Test void provisionDeduplicateRestartAndRejectWrongBinding() throws Exception {
        try(var db=new PostgreSQLContainer<>("postgres:17");
            var weed=new GenericContainer<>(DockerImageName.parse("chrislusf/seaweedfs:4.57"))
                .withCommand("server","-dir=/data","-s3","-ip=localhost","-ip.bind=0.0.0.0")
                .withExposedPorts(8333).waitingFor(Wait.forListeningPort())
                .withStartupTimeout(Duration.ofMinutes(2))) {
            db.start();
            weed.start();
            URI endpoint=URI.create("http://"+weed.getHost()+":"+weed.getMappedPort(8333));
            try(var client=client(endpoint)) {
                client.createBucket(r->r.bucket("riddler-cas-s3"));
            }
            var env=new HashMap<String,String>();
            env.put("STORAGE_PATH",root.resolve("remote").toString());
            env.put("DB_URL",db.getJdbcUrl());
            env.put("DB_USER",db.getUsername());
            env.put("DB_PASSWORD",db.getPassword());
            env.put("CAS_TENANT_ID",UUID.randomUUID().toString());
            env.put("CAS_SINGLE_HOST","true");
            env.put("CAS_S3_SINGLE_HOST","true");
            env.put("S3_ENDPOINT",endpoint.toString());
            env.put("S3_BUCKET","riddler-cas-s3");
            env.put("S3_PREFIX","blobs/");
            env.put("S3_ACCESS_KEY","test");
            env.put("S3_SECRET_KEY","test");
            env.put("S3_ALLOW_HTTP","true");
            env.put("CAS_GC_INTERVAL_MS","100");
            env.put("CAS_S3_RECONCILE_INTERVAL_MS","100");
            var config=new StorageConfiguration(env);
            var provider=StorageRegistry.discover(getClass().getClassLoader()).require("cas-s3");
            assertThrows(IOException.class,()->provider.open(config));
            CasS3StorageProvider.initialize(config);
            assertThrows(IOException.class,()->CasS3StorageProvider.initialize(config));
            assertThrows(IOException.class,()->new CasStorageProvider().open(config));
            UUID first,second;
            byte[] content={1,2,3};
            try(var storage=provider.open(config)) {
                first=storage.save("first","application/octet-stream",new ByteArrayInputStream(content)).id();
                second=storage.save("second","application/octet-stream",new ByteArrayInputStream(content)).id();
                assertNotEquals(first,second);
                assertEquals(2,storage.list(10,0).size());
                assertThrows(IOException.class,()->provider.open(config));
                assertTrue(storage.delete(first));
                assertTrue(storage.find(first).isEmpty());
                try(var in=storage.open(second)) { assertArrayEquals(content,in.readAllBytes()); }
            }
            try(var storage=provider.open(config)) {
                try(var in=storage.open(second)) { assertArrayEquals(content,in.readAllBytes()); }
                assertEquals(1,storage.list(10,0).size());
                // Wait for the duplicate candidate to be physically removed.
                long deadline=System.nanoTime()+Duration.ofSeconds(15).toNanos();
                try(var client=client(endpoint)) {
                    long count;
                    do {
                        count=client.listObjectsV2(r->r.bucket("riddler-cas-s3").prefix("blobs/"))
                                .contents().stream().filter(o->o.key().endsWith(".blob")).count();
                        if(count==1) break;
                        Thread.sleep(100);
                    } while(System.nanoTime()<deadline);
                    assertEquals(1,count);
                }
            }
            var wrong=new HashMap<>(env);
            wrong.put("CAS_TENANT_ID",UUID.randomUUID().toString());
            var wrongTenant=new StorageConfiguration(wrong);
            assertThrows(IOException.class,()->provider.open(wrongTenant));
            wrong=new HashMap<>(env);
            wrong.put("S3_PREFIX","wrong/");
            var wrongPrefix=new StorageConfiguration(wrong);
            assertThrows(IOException.class,()->provider.open(wrongPrefix));
            var insecure=new HashMap<>(env);
            insecure.put("S3_ALLOW_HTTP","false");
            assertThrows(IllegalArgumentException.class,()->provider.open(new StorageConfiguration(insecure)));
            var multiHost=new HashMap<>(env);
            multiHost.put("CAS_S3_SINGLE_HOST","false");
            assertThrows(IllegalArgumentException.class,()->provider.open(new StorageConfiguration(multiHost)));
            try(var storage=provider.open(config)) {
                assertTrue(storage.delete(second));
            }
            try(var storage=provider.open(config);
                var client=client(endpoint)) {
                assertTrue(storage.list(10,0).isEmpty());
                assertEquals(0,client.listObjectsV2(r->r.bucket("riddler-cas-s3").prefix("blobs/"))
                    .contents().stream().filter(o->o.key().endsWith(".blob")).count());
            }
        }
    }

    private static S3Client client(URI endpoint) {
        return S3Client.builder().endpointOverride(endpoint).region(Region.US_EAST_1)
                .forcePathStyle(true)
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create("test","test")))
                .overrideConfiguration(c->c.apiCallTimeout(Duration.ofSeconds(30))
                        .apiCallAttemptTimeout(Duration.ofSeconds(10))).build();
    }
}
