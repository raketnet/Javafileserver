package dk.dc.riddler.service;

import dk.dc.riddler.core.*;
import dk.dc.riddler.core.cas.*;
import org.junit.jupiter.api.Test;
import java.io.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.junit.jupiter.api.Assertions.*;

class CasLifecycleRegressionTest {
    @Test void failedAdapterShutdownCannotReportSuccessOrReleaseOwnership() throws Exception {
        var released=new AtomicBoolean();
        StorageOwnership owner=new StorageOwnership() {
            public void ensureHeld() {}
            public void close() { released.set(true); }
        };
        SharedContentRepository repo=(SharedContentRepository)java.lang.reflect.Proxy.newProxyInstance(
                SharedContentRepository.class.getClassLoader(),new Class<?>[]{SharedContentRepository.class},
                (proxy,method,args)->switch(method.getName()) {
                    case "pendingUploads","pendingCleanups","pendingPage","cleanupPage" -> List.of();
                    case "close" -> null;
                    default -> throw new AssertionError(method.getName());
                });
        BlobStore blobs=new BlobStore() {
            public BlobDescriptor put(BlobId id,InputStream in) { throw new AssertionError(); }
            public Optional<BlobDescriptor> find(BlobId id) { throw new AssertionError(); }
            public InputStream open(BlobId id) { throw new AssertionError(); }
            public boolean delete(BlobId id) { throw new AssertionError(); }
            public void close() throws IOException { throw new IOException("Injected close failure"); }
        };
        var c=DeduplicationCoordinator.recoverAndOpen(new TenantId(UUID.randomUUID()),repo,blobs,owner,16);
        assertThrows(IOException.class,c::close);
        assertThrows(IOException.class,c::close);
        assertFalse(released.get());
        assertThrows(IOException.class,()->c.list(1,0));
    }

    @Test void closeWithActiveReaderStopsAdmissionUntilRetry() throws Exception {
        var tenant=new TenantId(UUID.randomUUID());
        var id=UUID.randomUUID();
        var descriptor=new BlobDescriptor(BlobId.random(),1,"0".repeat(64));
        var reference=new BlobReference(ContentKey.from(tenant,descriptor),descriptor);
        var file=new SharedFileMetadata(tenant,new FileMetadata(id,"a","text/plain",descriptor,
                java.time.Instant.now()),reference);
        var released=new AtomicBoolean();
        StorageOwnership owner=new StorageOwnership() {
            public void ensureHeld() {}
            public void close() { released.set(true); }
        };
        SharedContentRepository repo=(SharedContentRepository)java.lang.reflect.Proxy.newProxyInstance(
                SharedContentRepository.class.getClassLoader(),new Class<?>[]{SharedContentRepository.class},
                (proxy,method,args)->switch(method.getName()) {
                    case "pendingPage","cleanupPage" -> List.of();
                    case "find" -> Optional.of(file);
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
        try(var stream=c.open(id)) {
            assertThrows(IOException.class,c::close);
            assertFalse(released.get());
            assertThrows(UploadCapacityException.class,()->c.open(id));
            assertThrows(UploadCapacityException.class,()->c.save("b","text/plain",new ByteArrayInputStream(new byte[]{2})));
            assertEquals(1,stream.read());
        }
        c.close();
        assertTrue(released.get());
    }

    @Test void readerLeaseIsRetainedWhenUnderlyingCloseFails() throws Exception {
        var fail=new AtomicBoolean(true);
        var manager=new ReaderLeaseManager(new Object());
        var id=BlobId.random();
        BlobStore blobs=new BlobStore() {
            public BlobDescriptor put(BlobId id,InputStream in) { throw new AssertionError(); }
            public Optional<BlobDescriptor> find(BlobId id) { throw new AssertionError(); }
            public boolean delete(BlobId id) { throw new AssertionError(); }
            public InputStream open(BlobId id) {
                return new ByteArrayInputStream(new byte[]{1}) {
                    @Override public void close() throws IOException {
                        if(fail.getAndSet(false)) throw new IOException("Injected stream close failure");
                    }
                };
            }
        };
        var stream=manager.open(blobs,id);
        assertThrows(IOException.class,stream::close);
        assertTrue(manager.containsKey(id));
        stream.close();
        stream.close();
        assertTrue(manager.isEmpty());
    }
}
