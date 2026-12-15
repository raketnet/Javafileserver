package dk.dc.riddler.s3;

import dk.dc.riddler.core.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.services.s3.S3Client;
import java.io.*;
import java.lang.reflect.Proxy;
import java.nio.file.*;
import static org.junit.jupiter.api.Assertions.*;

class S3FailureTest {
    @TempDir Path staging;
    @Test void transportFailureIsNeverAbsenceAndReleasesStaging() throws Exception {
        var client=(S3Client)Proxy.newProxyInstance(S3Client.class.getClassLoader(),
                new Class<?>[]{S3Client.class},(p,m,a)-> {
                    if(m.getName().equals("close")) return null;
                    throw SdkClientException.create("injected transport failure");
                });
        try(var store=new S3BlobStore(client,"test-bucket","blobs/",staging,3,1)) {
            var id=BlobId.random();
            assertThrows(IOException.class,()->store.find(id));
            assertThrows(IOException.class,()->store.open(id));
            assertThrows(IOException.class,()->store.delete(id));
            for(int i=0;i<2;i++) {
                var failure=assertThrows(IOException.class,()->store.put(id,new ByteArrayInputStream(new byte[]{1})));
                assertInstanceOf(SdkClientException.class,failure.getCause());
                try(var files=Files.list(staging)) { assertEquals(0,files.count()); }
            }
        }
    }
}
