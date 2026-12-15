package dk.dc.riddler.s3;

import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;
import software.amazon.awssdk.auth.credentials.*;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.core.sync.RequestBody;
import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class S3NamespaceTest {
    @Test void provisionAndVerifyWithoutRebinding() throws Exception {
        try(var weed=new GenericContainer<>(DockerImageName.parse("chrislusf/seaweedfs:4.57"))
                .withCommand("server","-dir=/data","-s3","-ip=localhost","-ip.bind=0.0.0.0")
                .withExposedPorts(8333).waitingFor(Wait.forListeningPort())
                .withStartupTimeout(Duration.ofMinutes(2))) {
            weed.start();
            try(var client=S3Client.builder()
                    .endpointOverride(URI.create("http://"+weed.getHost()+":"+weed.getMappedPort(8333)))
                    .region(Region.US_EAST_1).forcePathStyle(true)
                    .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create("test","test")))
                    .overrideConfiguration(c->c.apiCallTimeout(Duration.ofSeconds(30))).build()) {
                String bucket="namespace-test";
                client.createBucket(r->r.bucket(bucket));
                var ns=new S3Namespace(client,bucket,"first/");
                UUID id=UUID.randomUUID();
                assertThrows(IOException.class,ns::read);
                ns.initialize(id);
                ns.verify(id);
                assertThrows(IOException.class,()->ns.verify(UUID.randomUUID()));
                assertThrows(IOException.class,()->ns.initialize(UUID.randomUUID()));
                assertEquals(id,ns.read());
                client.putObject(r->r.bucket(bucket).key("populated/existing.blob"),RequestBody.fromString("data"));
                assertThrows(IOException.class,()->new S3Namespace(client,bucket,"populated/").initialize(id));
                client.putObject(r->r.bucket(bucket).key("broken/.riddler-cas-namespace"),RequestBody.fromString("bad"));
                assertThrows(IOException.class,()->new S3Namespace(client,bucket,"broken/").read());
                var second=new S3Namespace(client,bucket,"second/");
                UUID other=UUID.randomUUID();
                second.initialize(other);
                second.verify(other);
                ns.verify(id);
            }
        }
    }
}
