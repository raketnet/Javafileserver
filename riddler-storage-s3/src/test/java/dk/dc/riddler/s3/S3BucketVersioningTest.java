package dk.dc.riddler.s3;

import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetBucketVersioningResponse;
import software.amazon.awssdk.core.exception.SdkClientException;
import java.io.IOException;
import java.lang.reflect.Proxy;
import static org.junit.jupiter.api.Assertions.*;

class S3BucketVersioningTest {
    @Test void acceptsOnlyUnversionedBucket() throws Exception {
        S3Backend.verifyUnversioned(client(null,false),"test");
        for(String status:new String[]{"Enabled","Suspended","FutureUnknownStatus"}) {
            var failure=assertThrows(IOException.class,
                    ()->S3Backend.verifyUnversioned(client(status,false),"test"));
            assertTrue(failure.getMessage().contains("without versioning"));
        }
    }

    @Test void rejectsUnavailableVersioningInformation() {
        var failure=assertThrows(IOException.class,
                ()->S3Backend.verifyUnversioned(client(null,true),"test"));
        assertInstanceOf(SdkClientException.class,failure.getCause());
    }

    private static S3Client client(String status,boolean unavailable) {
        return (S3Client)Proxy.newProxyInstance(S3Client.class.getClassLoader(),
                new Class<?>[]{S3Client.class},(p,m,a)-> {
                    if(m.getName().equals("getBucketVersioning")) {
                        if(unavailable) throw SdkClientException.create("unavailable");
                        return GetBucketVersioningResponse.builder().status(status).build();
                    }
                    if(m.getName().equals("close")) return null;
                    throw new AssertionError(m.getName());
                });
    }
}
