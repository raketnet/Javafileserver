package dk.dc.riddler.s3;

import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;
import software.amazon.awssdk.auth.credentials.*;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.*;
import software.amazon.awssdk.services.s3.model.*;
import java.net.URI;
import java.time.Duration;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

class SeaweedCompatibilityTest {
    @Test void conditionalCreatePreservesExactlyOneWinner() throws Exception {
        try(var weed=new GenericContainer<>(DockerImageName.parse("chrislusf/seaweedfs:4.57"))
                .withCommand("server","-dir=/data","-s3","-ip=localhost","-ip.bind=0.0.0.0")
                .withExposedPorts(8333).waitingFor(Wait.forListeningPort())
                .withStartupTimeout(Duration.ofMinutes(2))) {
            weed.start();
            try(var client=S3Client.builder()
                    .endpointOverride(URI.create("http://"+weed.getHost()+":"+weed.getMappedPort(8333)))
                    .region(Region.US_EAST_1)
                    .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create("test","test")))
                    .forcePathStyle(true)
                    .overrideConfiguration(c->c.apiCallTimeout(Duration.ofSeconds(30))
                        .apiCallAttemptTimeout(Duration.ofSeconds(10)))
                    .build()) {
                String bucket="riddler-compatibility";
                client.createBucket(b->b.bucket(bucket));
                verifyChecksumEnforcement(client,bucket);
                for(int i=0;i<20;i++) {
                    String key="race-"+i;
                    var ready=new CountDownLatch(2);
                    var start=new CountDownLatch(1);
                    try(var executor=Executors.newFixedThreadPool(2)) {
                        var a=executor.submit(()->attempt(client,bucket,key,"first",ready,start));
                        var b=executor.submit(()->attempt(client,bucket,key,"second",ready,start));
                        try { assertTrue(ready.await(5,TimeUnit.SECONDS)); }
                        finally { start.countDown(); }
                        boolean first=a.get(40,TimeUnit.SECONDS), second=b.get(40,TimeUnit.SECONDS);
                        assertNotEquals(first,second,"Exactly one conditional write must succeed");
                        assertEquals(first?"first":"second",client.getObjectAsBytes(r->r.bucket(bucket).key(key)).asUtf8String());
                        assertThrows(S3Exception.class,()->client.putObject(
                            PutObjectRequest.builder().bucket(bucket).key(key).ifNoneMatch("*").build(),
                            RequestBody.fromString("overwrite")));
                        assertEquals(first?"first":"second",client.getObjectAsBytes(r->r.bucket(bucket).key(key)).asUtf8String());
                    }
                }
            }
        }
    }

    private static void verifyChecksumEnforcement(S3Client client,String bucket) throws Exception {
        byte[] payload="checksum-probe".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        var digest=java.security.MessageDigest.getInstance("SHA-256");
        String correct=java.util.Base64.getEncoder().encodeToString(digest.digest(payload));
        String wrong=java.util.Base64.getEncoder().encodeToString(new byte[32]);
        client.putObject(PutObjectRequest.builder().bucket(bucket).key("valid-checksum")
                .ifNoneMatch("*").checksumSHA256(correct).build(),RequestBody.fromBytes(payload));
        assertArrayEquals(payload,client.getObjectAsBytes(r->r.bucket(bucket).key("valid-checksum")).asByteArray());
        var rejected=assertThrows(S3Exception.class,()->client.putObject(
                PutObjectRequest.builder().bucket(bucket).key("invalid-checksum")
                    .ifNoneMatch("*").checksumSHA256(wrong).build(),RequestBody.fromBytes(payload)),
                "Backend must reject incorrect SHA-256 rather than silently accepting it");
        assertEquals(400,rejected.statusCode());
        var missing=assertThrows(S3Exception.class,()->client.getObjectAsBytes(
                r->r.bucket(bucket).key("invalid-checksum")));
        assertEquals(404,missing.statusCode(),"Rejected upload must not publish an object");
    }

    private static boolean attempt(S3Client client,String bucket,String key,String value,
                                   CountDownLatch ready,CountDownLatch start) throws InterruptedException {
        ready.countDown();
        start.await();
        try {
            client.putObject(PutObjectRequest.builder().bucket(bucket).key(key).ifNoneMatch("*").build(),
                RequestBody.fromString(value));
            return true;
        } catch(S3Exception e) {
            if(e.statusCode()==409 || e.statusCode()==412) return false;
            throw e;
        }
    }
}
