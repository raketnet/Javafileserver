package dk.dc.riddler.s3;

import dk.dc.riddler.core.BlobId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.PutObjectResponse;
import java.io.*;
import java.lang.reflect.Proxy;
import java.nio.file.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class S3StagingFailureTest {
    @TempDir Path staging;

    @Test void refusesFurtherUploadsAfterStageDeletionFails() throws Exception {
        var uploads=new AtomicInteger();
        var client=(S3Client)Proxy.newProxyInstance(S3Client.class.getClassLoader(),
                new Class<?>[]{S3Client.class},(p,m,a)-> {
                    if(m.getName().equals("close")) return null;
                    if(m.getName().equals("putObject")) {
                        uploads.incrementAndGet();
                        // Deterministic filesystem fault: replace stage with nonempty directory.
                        // The proxy never reads the RequestBody or publishes a remote object.
                        Path stage;
                        try(var files=Files.list(staging)) { stage=files.findFirst().orElseThrow(); }
                        Files.delete(stage);
                        Files.createDirectory(stage);
                        Files.writeString(stage.resolve("retained"),"fault");
                        return PutObjectResponse.builder().build();
                    }
                    throw new AssertionError(m.getName());
                });
        try(var store=new S3BlobStore(client,"test","blobs/",staging,16,2)) {
            var failure=assertThrows(IOException.class,()->store.put(BlobId.random(),new ByteArrayInputStream(new byte[]{1})));
            assertInstanceOf(DirectoryNotEmptyException.class,failure);
            var rejected=assertThrows(IOException.class,()->store.put(BlobId.random(),new ByteArrayInputStream(new byte[]{2})));
            assertSame(failure,rejected.getCause());
            assertEquals(1,uploads.get());
            try(var entries=Files.list(staging)) { assertEquals(1,entries.count()); }
        }
    }
}
