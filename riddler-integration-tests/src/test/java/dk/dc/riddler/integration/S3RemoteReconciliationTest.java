package dk.dc.riddler.integration;

import dk.dc.riddler.core.*;
import dk.dc.riddler.core.cas.*;
import dk.dc.riddler.filesystem.FilesystemStorageOwnership;
import dk.dc.riddler.postgres.PostgresSharedContentRepository;
import dk.dc.riddler.s3.S3BlobStore;
import dk.dc.riddler.s3.S3Namespace;
import dk.dc.riddler.service.RemoteReconciliation;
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
import java.time.*;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class S3RemoteReconciliationTest {
    @TempDir Path root;

    @Test void delayedRemotePublicationIsRemovedAfterRestartWithoutTouchingLiveContent() throws Exception {
        try(var db=new PostgreSQLContainer<>("postgres:17");
            var weed=new GenericContainer<>(DockerImageName.parse("chrislusf/seaweedfs:4.57"))
                .withCommand("server","-dir=/data","-s3","-ip=localhost","-ip.bind=0.0.0.0")
                .withExposedPorts(8333).waitingFor(Wait.forListeningPort())
                .withStartupTimeout(Duration.ofMinutes(2))) {
            db.start();
            weed.start();
            var endpoint=URI.create("http://"+weed.getHost()+":"+weed.getMappedPort(8333));
            String bucket="remote-recovery";
            UUID namespace=UUID.randomUUID();
            var tenant=new TenantId(UUID.randomUUID());
            var late=reserve(tenant,1);
            var live=reserve(tenant,2);
            var pending=reserve(tenant,3);
            try(var client=client(endpoint)) {
                client.createBucket(r->r.bucket(bucket));
                new S3Namespace(client,bucket,"blobs/").initialize(namespace);
            }
            try(var owner=FilesystemStorageOwnership.acquire(root);
                var repo=new PostgresSharedContentRepository(db.getJdbcUrl(),db.getUsername(),db.getPassword());
                var blobs=new S3BlobStore(client(endpoint),bucket,"blobs/",root.resolve("stage"),16,2)) {
                repo.reserve(late);
                repo.reserve(live);
                repo.reserve(pending);
                repo.abandon(tenant,late.operationId());
                assertFalse(blobs.delete(late.candidateId()));
                repo.completeCleanup(new BlobCleanup(tenant,late.candidateId()));
                var descriptor=blobs.put(live.candidateId(),new ByteArrayInputStream(new byte[]{2}));
                repo.publishNew(tenant,live.operationId(),descriptor);
                blobs.put(pending.candidateId(),new ByteArrayInputStream(new byte[]{3}));
                var sweep=new RemoteReconciliation(tenant,repo,blobs,owner);
                assertEquals(1,sweep.batch(1).completed());
                // Model a request that completes remotely after cleanup acknowledgement.
                blobs.put(late.candidateId(),new ByteArrayInputStream(new byte[]{9}));
                assertTrue(blobs.find(late.candidateId()).isPresent());
            }
            // Recreate all client-side resources and verify durable marker and catalog.
            try(var verifier=client(endpoint)) {
                new S3Namespace(verifier,bucket,"blobs/").verify(namespace);
            }
            try(var owner=FilesystemStorageOwnership.acquire(root);
                var repo=new PostgresSharedContentRepository(db.getJdbcUrl(),db.getUsername(),db.getPassword());
                var blobs=new S3BlobStore(client(endpoint),bucket,"blobs/",root.resolve("stage"),16,2)) {
                var sweep=new RemoteReconciliation(tenant,repo,blobs,owner);
                assertEquals(1,sweep.batch(1).completed());
                assertTrue(blobs.find(late.candidateId()).isEmpty());
                assertTrue(blobs.find(live.candidateId()).isPresent());
                assertTrue(blobs.find(pending.candidateId()).isPresent());
                assertEquals(1,sweep.batch(1).completed());
            }
        }
    }

    private static CandidateUpload reserve(TenantId tenant,long id) {
        return new CandidateUpload(tenant,UUID.randomUUID(),UUID.randomUUID(),
                new BlobId(new UUID(0,id)),"test","application/octet-stream",Instant.now());
    }

    private static S3Client client(URI endpoint) {
        return S3Client.builder().endpointOverride(endpoint).region(Region.US_EAST_1)
                .forcePathStyle(true)
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create("test","test")))
                .overrideConfiguration(c->c.apiCallTimeout(Duration.ofSeconds(30))
                        .apiCallAttemptTimeout(Duration.ofSeconds(10))).build();
    }
}
