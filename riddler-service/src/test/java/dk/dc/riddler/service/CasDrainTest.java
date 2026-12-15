package dk.dc.riddler.service;

import dk.dc.riddler.core.*;
import dk.dc.riddler.core.cas.*;
import org.junit.jupiter.api.Test;
import java.io.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.junit.jupiter.api.Assertions.*;

class CasDrainTest {
    @Test void timeoutRetainsOwnershipAndRejectsNewReadersUntilDrainCompletes() throws Exception {
        var tenant=new TenantId(UUID.randomUUID());
        var candidate=new CandidateUpload(tenant,UUID.randomUUID(),UUID.randomUUID(),BlobId.random(),
                "test","text/plain",java.time.Instant.now());
        var descriptor=new BlobDescriptor(candidate.candidateId(),1,"a".repeat(64));
        var metadata=candidate.metadata(new BlobReference(ContentKey.from(tenant,descriptor),descriptor));
        var released=new AtomicBoolean();
        StorageOwnership owner=new StorageOwnership() {
            public void ensureHeld() throws IOException { if(released.get()) throw new IOException("released"); }
            public void close() { released.set(true); }
        };
        SharedContentRepository repo=(SharedContentRepository)java.lang.reflect.Proxy.newProxyInstance(
                SharedContentRepository.class.getClassLoader(),new Class<?>[]{SharedContentRepository.class},
                (proxy,method,args)->switch(method.getName()) {
                    case "pendingUploads","pendingCleanups","pendingPage","cleanupPage" -> List.of();
                    case "find" -> Optional.of(metadata);
                    case "close" -> null;
                    default -> throw new AssertionError(method.getName());
                });
        BlobStore blobs=new BlobStore() {
            public BlobDescriptor put(BlobId id,InputStream in) { throw new AssertionError(); }
            public Optional<BlobDescriptor> find(BlobId id) { throw new AssertionError(); }
            public InputStream open(BlobId id) { return new ByteArrayInputStream(new byte[]{1}); }
            public boolean delete(BlobId id) { throw new AssertionError(); }
        };
        var c=DeduplicationCoordinator.recoverAndOpen(tenant,repo,blobs,owner,16);
        try(var stream=c.open(candidate.fileId())) {
            assertThrows(IOException.class,()->c.drainAndClose(Duration.ZERO));
            assertFalse(released.get());
            assertThrows(UploadCapacityException.class,()->c.open(candidate.fileId()));
            assertThrows(UploadCapacityException.class,()->c.save("test","text/plain",new ByteArrayInputStream(new byte[]{1})));
            assertEquals(1,stream.read());
        }
        c.drainAndClose(Duration.ofSeconds(1));
        assertTrue(released.get());
        c.drainAndClose(Duration.ZERO);
    }
}
