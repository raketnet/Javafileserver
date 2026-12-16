package dk.dc.riddler.s3;

import dk.dc.riddler.core.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import software.amazon.awssdk.services.s3.S3Client;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.*;
import static org.junit.jupiter.api.Assertions.*;

class S3StagingRecoveryTest {
    @TempDir Path staging;
    @Test void removesOnlyOwnedStagingEntries() throws Exception {
        var client=(S3Client)Proxy.newProxyInstance(S3Client.class.getClassLoader(),
            new Class<?>[]{S3Client.class},(p,m,a)-> {
                if(m.getName().equals("close")) return null;
                throw new AssertionError(m.getName());
            });
        var held=new java.util.concurrent.atomic.AtomicBoolean(false);
        var owner=new StorageOwnership() {
            public void ensureHeld() throws IOException { if(!held.get()) throw new IOException("not held"); }
            public void close() { held.set(false); }
        };
        var abandoned=Files.writeString(staging.resolve(".s3-stage-abandoned.tmp"),"stage");
        var unrelated=Files.writeString(staging.resolve("unrelated"),"keep");
        try(var store=new S3BlobStore(client,"test","blobs/",staging,16,2)) {
            assertThrows(IOException.class,()->store.recoverStaging(owner));
            assertTrue(Files.exists(abandoned));
            held.set(true);
            store.recoverStaging(owner);
            assertFalse(Files.exists(abandoned));
            assertTrue(Files.exists(unrelated));
        }
    }
}
