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

    @Test
    @org.junit.jupiter.api.condition.EnabledIfSystemProperty(named="riddler.s3.buffers",matches="true")
    void compareRemoteStreams() throws Exception {
        byte[] payload=new byte[10*1024*1024];
        new java.util.Random(42).nextBytes(payload);
        var bean=(com.sun.management.ThreadMXBean)java.lang.management.ManagementFactory.getThreadMXBean();
        assertTrue(bean.isThreadAllocatedMemorySupported());
        bean.setThreadAllocatedMemoryEnabled(true);
        long thread=Thread.currentThread().threadId();
        var sizes=new java.util.ArrayList<>(java.util.List.of(8192,32768,65536,262144));
        try(var store=openStore(payload.length)) {
            var a=BlobId.random();var b=BlobId.random();
            var first=store.put(a,new ByteArrayInputStream(payload));
            var second=store.put(b,new ByteArrayInputStream(payload));
            assertEquals(first.checksum(),second.checksum());
            assertEquals(payload.length,first.size());
            assertEquals(payload.length,second.size());
            for(int trial=1;trial<=3;trial++) {
                java.util.Collections.shuffle(sizes,new java.util.Random(42L+trial));
                for(int size:sizes) {
                    for(int i=0;i<5;i++) compareStreams(store,a,b,size,payload.length);
                    long[] samples=new long[30];
                    long allocated=bean.getThreadAllocatedBytes(thread);
                    for(int i=0;i<samples.length;i++) {
                        long start=System.nanoTime();
                        compareStreams(store,a,b,size,payload.length);
                        samples[i]=System.nanoTime()-start;
                    }
                    long bytes=bean.getThreadAllocatedBytes(thread)-allocated;
                    java.util.Arrays.sort(samples);
                    System.out.printf(java.util.Locale.ROOT,
                        "S3_BUFFER,%d,%d,%.6f,%.6f,%.6f,%d%n",
                        trial,size,samples[14]/1e6,samples[28]/1e6,samples[29]/1e6,bytes/30);
                }
            }
            assertTrue(store.delete(a));assertTrue(store.delete(b));
        }
    }

    private static void compareStreams(BlobStore store,BlobId a,BlobId b,int bufferSize,long expected)
            throws IOException {
        try(var first=store.open(a);var second=store.open(b)) {
            byte[] left=new byte[bufferSize],right=new byte[bufferSize];
            long count=0;
            while(true) {
                int n=first.readNBytes(left,0,left.length);
                int m=second.readNBytes(right,0,right.length);
                if(n!=m || !java.util.Arrays.equals(left,0,n,right,0,m))
                    throw new AssertionError("Remote content mismatch");
                if(n==0)break;
                if(n>expected-count)throw new AssertionError("Remote content exceeds descriptor");
                count+=n;
            }
            assertEquals(expected,count);
        }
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
