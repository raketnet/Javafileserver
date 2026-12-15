package dk.dc.riddler.integration;

import dk.dc.riddler.composed.*;
import dk.dc.riddler.core.*;
import dk.dc.riddler.core.cas.*;
import dk.dc.riddler.postgres.PostgresSharedContentRepository;
import dk.dc.riddler.spi.StorageConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;
import software.amazon.awssdk.auth.credentials.*;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class CasS3MigrationCommandTest {
    @TempDir Path temp;

    @Test void resumesOfflineCopyAndPreservesMetadataBytesAndDeduplication() throws Exception {
        try(var sourceDb=new PostgreSQLContainer<>("postgres:17");
            var targetDb=new PostgreSQLContainer<>("postgres:17");
            var weed=new GenericContainer<>(DockerImageName.parse("chrislusf/seaweedfs:4.57"))
                .withCommand("server","-dir=/data","-s3","-ip=localhost","-ip.bind=0.0.0.0")
                .withExposedPorts(8333).waitingFor(Wait.forListeningPort())
                .withStartupTimeout(Duration.ofMinutes(2))) {
            sourceDb.start();
            targetDb.start();
            weed.start();
            URI endpoint=URI.create("http://"+weed.getHost()+":"+weed.getMappedPort(8333));
            String bucket="riddler-migration";
            try(var client=client(endpoint)) { client.createBucket(r->r.bucket(bucket)); }

            var tenant=new TenantId(UUID.randomUUID());
            Path sourceRoot=temp.resolve("source"), targetRoot=temp.resolve("target");
            var sourceConfig=new StorageConfiguration(Map.of(
                "STORAGE_PATH",sourceRoot.toString(),"DB_URL",sourceDb.getJdbcUrl(),
                "DB_USER",sourceDb.getUsername(),"DB_PASSWORD",sourceDb.getPassword(),
                "CAS_SINGLE_HOST","true","CAS_TENANT_ID",tenant.value().toString()));
            CasStorageProvider.initialize(sourceConfig);
            FileRecord first,second,unique;
            byte[] shared={1,2,3}, different={4,5};
            try(var source=new CasStorageProvider().open(sourceConfig)) {
                first=source.save("first","text/plain",new ByteArrayInputStream(shared));
                second=source.save("second","application/octet-stream",new ByteArrayInputStream(shared));
                unique=source.save("unique","application/octet-stream",new ByteArrayInputStream(different));
            }
            var env=new HashMap<>(Map.ofEntries(
                Map.entry("STORAGE_PATH",targetRoot.toString()),
                Map.entry("DB_URL",targetDb.getJdbcUrl()),Map.entry("DB_USER",targetDb.getUsername()),
                Map.entry("DB_PASSWORD",targetDb.getPassword()),Map.entry("CAS_SINGLE_HOST","true"),
                Map.entry("CAS_S3_SINGLE_HOST","true"),Map.entry("CAS_TENANT_ID",tenant.value().toString()),
                Map.entry("S3_ENDPOINT",endpoint.toString()),Map.entry("S3_BUCKET",bucket),
                Map.entry("S3_PREFIX","blobs/"),Map.entry("S3_ACCESS_KEY","test"),
                Map.entry("S3_SECRET_KEY","test"),Map.entry("S3_ALLOW_HTTP","true"),
                Map.entry("SOURCE_STORAGE_PATH",sourceRoot.toString()),
                Map.entry("SOURCE_DB_URL",sourceDb.getJdbcUrl()),
                Map.entry("SOURCE_DB_USER",sourceDb.getUsername()),Map.entry("SOURCE_DB_PASSWORD",sourceDb.getPassword()),
                Map.entry("MIGRATION_PAGE_SIZE","1")));
            var target=new StorageConfiguration(env);
            CasS3StorageProvider.initialize(target);
            assertThrows(IllegalArgumentException.class,()->CasS3MigrationCommand.copy(env));
            env.put("MIGRATION_OFFLINE_SNAPSHOT","true");

            // Model a previously interrupted copy with a reserved identity and a late candidate.
            var interrupted=new CandidateUpload(tenant,UUID.randomUUID(),first.id(),BlobId.random(),
                    first.name(),first.contentType(),first.createdAt());
            try(var repo=new PostgresSharedContentRepository(targetDb.getJdbcUrl(),targetDb.getUsername(),targetDb.getPassword());
                var client=client(endpoint)) {
                repo.reserve(interrupted);
                client.putObject(r->r.bucket(bucket).key("blobs/"+interrupted.candidateId().value()+".blob"),
                    software.amazon.awssdk.core.sync.RequestBody.fromBytes(shared));
            }

            assertEquals(3,CasS3MigrationCommand.copy(env));
            assertEquals(3,CasS3MigrationCommand.copy(env));
            try(var repo=new PostgresSharedContentRepository(targetDb.getJdbcUrl(),targetDb.getUsername(),targetDb.getPassword())) {
                for(var record:List.of(first,second,unique))
                    assertEquals(record,repo.find(tenant,record.id()).orElseThrow().toFileRecord());
                assertEquals(repo.find(tenant,first.id()).orElseThrow().reference(),
                    repo.find(tenant,second.id()).orElseThrow().reference());
                assertNotEquals(repo.find(tenant,first.id()).orElseThrow().reference(),
                    repo.find(tenant,unique.id()).orElseThrow().reference());
                assertTrue(repo.pendingUploads(tenant).isEmpty());
                assertTrue(repo.pendingCleanups(tenant).isEmpty());
            }
            try(var remote=new CasS3StorageProvider().open(target);
                var source=new CasStorageProvider().open(sourceConfig);
                var client=client(endpoint)) {
                assertEquals(3,remote.list(10,0).size());
                assertEquals(3,source.list(10,0).size());
                for(var record:List.of(first,second,unique)) {
                    byte[] expected=record.id().equals(unique.id())?different:shared;
                    try(var in=remote.open(record.id());var original=source.open(record.id())) {
                        assertArrayEquals(expected,in.readAllBytes());
                        assertArrayEquals(expected,original.readAllBytes());
                    }
                }
                assertEquals(2,client.listObjectsV2(r->r.bucket(bucket).prefix("blobs/"))
                    .contents().stream().filter(o->o.key().endsWith(".blob")).count());
            }
            var overlap=new HashMap<>(env);
            overlap.put("SOURCE_STORAGE_PATH",targetRoot.toString());
            assertThrows(IllegalArgumentException.class,()->CasS3MigrationCommand.copy(overlap));
            var sameDb=new HashMap<>(env);
            sameDb.put("SOURCE_DB_URL",targetDb.getJdbcUrl());
            assertThrows(IllegalArgumentException.class,()->CasS3MigrationCommand.copy(sameDb));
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
