package dk.dc.riddler.service;

import dk.dc.riddler.core.*;
import dk.dc.riddler.core.cas.*;
import org.junit.jupiter.api.Test;
import java.io.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class RemoteReconciliationTest {
    @Test void rotatesPastTransientFailureAndRetriesWithoutDeletingAfterOwnershipLoss() throws Exception {
        var tenant=new TenantId(UUID.randomUUID());
        var first=new BlobId(new UUID(0,1));
        var second=new BlobId(new UUID(0,2));
        var calls=new ArrayList<BlobId>();
        var held=new java.util.concurrent.atomic.AtomicBoolean(true);
        var owner=new StorageOwnership() {
            public void ensureHeld() throws IOException { if(!held.get()) throw new IOException("lost"); }
            public void close() { held.set(false); }
        };
        var blobs=new BlobStore() {
            public BlobDescriptor put(BlobId id,InputStream in) { throw new AssertionError(); }
            public Optional<BlobDescriptor> find(BlobId id) { throw new AssertionError(); }
            public InputStream open(BlobId id) { throw new AssertionError(); }
            public boolean delete(BlobId id) throws IOException {
                calls.add(id);
                if(calls.size()==1) throw new IOException("temporary failure");
                return true;
            }
        };
        CleanedGenerationCatalog catalog=(t,after,limit)->after==null
            ?List.of(new BlobCleanup(t,first))
            :after.equals(first)?List.of(new BlobCleanup(t,second)):List.of();
        var sweep=new RemoteReconciliation(tenant,catalog,blobs,owner);
        assertEquals(1,sweep.batch(1).failed());
        assertEquals(1,sweep.batch(1).completed());
        assertEquals(1,sweep.batch(1).completed());
        assertEquals(List.of(first,second,first),calls);
        owner.close();
        assertThrows(IOException.class,()->sweep.batch(1));
        assertEquals(3,calls.size());
    }
}
