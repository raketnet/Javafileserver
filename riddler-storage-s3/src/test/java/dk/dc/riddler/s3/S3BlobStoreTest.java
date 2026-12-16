package dk.dc.riddler.s3;

import dk.dc.riddler.core.*;
import dk.dc.riddler.testsupport.BlobStoreContract;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;
import software.amazon.awssdk.auth.credentials.*;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import java.io.*;
import java.net.URI;
import java.nio.file.*;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

class S3BlobStoreTest extends BlobStoreContract {
    static GenericContainer<?> weed;
    @TempDir Path staging;

    @BeforeAll static void start() {
        weed=new GenericContainer<>(DockerImageName.parse("chrislusf/seaweedfs:4.57"))
                .withCommand("server","-dir=/data","-s3","-ip=localhost","-ip.bind=0.0.0.0")
                .withExposedPorts(8333).waitingFor(Wait.forListeningPort())
                .withStartupTimeout(Duration.ofMinutes(2));
        weed.start();
    }

    @AfterAll static void stop() { if(weed!=null) weed.close(); }

    private static S3Client client() {
        return S3Client.builder()
                .endpointOverride(URI.create("http://"+weed.getHost()+":"+weed.getMappedPort(8333)))
                .region(Region.US_EAST_1)
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create("test","test")))
                .forcePathStyle(true)
                .overrideConfiguration(c->c.apiCallTimeout(Duration.ofSeconds(30))
                        .apiCallAttemptTimeout(Duration.ofSeconds(10)))
                .build();
    }

    @Override protected BlobStore openStore(long maxBytes) throws Exception {
        var client=client();
        String bucket="contract-"+UUID.randomUUID();
        try {
            client.createBucket(b->b.bucket(bucket));
            return new S3BlobStore(client,bucket,"blobs/",staging,maxBytes,2);
        } catch(Exception e) { client.close(); throw e; }
    }

    @Test void concurrentWritesPreserveWinnerAndRemoveStages() throws Exception {
        var id=BlobId.random();
        try(var store=openStore(3);var pool=Executors.newFixedThreadPool(2)) {
            var start=new CountDownLatch(1);
            var first=pool.submit(()->attempt(store,id,(byte)1,start));
            var second=pool.submit(()->attempt(store,id,(byte)2,start));
            start.countDown();
            boolean a=first.get(40,TimeUnit.SECONDS), b=second.get(40,TimeUnit.SECONDS);
            assertNotEquals(a,b);
            try(var in=store.open(id)) {
                assertArrayEquals(new byte[]{(byte)(a?1:2)},in.readAllBytes());
            }
        }
        try(var files=Files.list(staging)) { assertEquals(0,files.count()); }
    }

    private static boolean attempt(BlobStore store,BlobId id,byte value,CountDownLatch start) throws Exception {
        start.await();
        try { store.put(id,new ByteArrayInputStream(new byte[]{value})); return true; }
        catch(IOException e) {
            if(e.getCause() instanceof software.amazon.awssdk.services.s3.model.S3Exception s
                    && (s.statusCode()==409 || s.statusCode()==412)) return false;
            throw e;
        }
    }

    @Test void unavailableOrWrongBucketDoesNotBecomeMissingBlob() throws Exception {
        try(var store=new S3BlobStore(client(),"absent-"+UUID.randomUUID(),"blobs/",staging,3,1)) {
            assertThrows(IOException.class,()->store.find(BlobId.random()));
        }
    }
}
