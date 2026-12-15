package dk.dc.riddler.testsupport;

import dk.dc.riddler.core.BlobId;
import dk.dc.riddler.core.BlobStore;
import dk.dc.riddler.core.UploadTooLargeException;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.*;

/** Shared contract for bounded, immutable blob adapters. */
public abstract class BlobStoreContract {
    protected abstract BlobStore openStore(long maxBytes) throws Exception;

    @Test
    public void roundTripAndImmutableIdentity() throws Exception {
        var id = BlobId.random();
        byte[] content = {1, 2, 3};
        try (var store = openStore(3)) {
            var descriptor = store.put(id, new ByteArrayInputStream(content));
            assertEquals(id, descriptor.id());
            assertEquals(3, descriptor.size());
            assertEquals("039058c6f2c0cb492c533b0a4d14ef77cc0f78abccced5287d84a1a2011cfb81",
                    descriptor.checksum());
            assertEquals(descriptor, store.find(id).orElseThrow());
            assertThrows(IOException.class, () -> store.put(id, new ByteArrayInputStream(new byte[]{9})));
            try (var input = store.open(id)) {
                assertArrayEquals(content, input.readAllBytes());
            }
            assertTrue(store.delete(id));
            assertFalse(store.delete(id));
            assertTrue(store.find(id).isEmpty());
            assertThrows(IOException.class, () -> store.open(id));
        }
    }

    @Test
    public void incompleteAndOversizedUploadsAreNotPublished() throws Exception {
        try (var store = openStore(3)) {
            var oversized = BlobId.random();
            assertThrows(UploadTooLargeException.class,
                    () -> store.put(oversized, new ByteArrayInputStream(new byte[4])));
            assertTrue(store.find(oversized).isEmpty());
            var interrupted = BlobId.random();
            var failing = new InputStream() {
                int calls;
                @Override public int read() throws IOException {
                    if (calls++ == 0) return 1;
                    throw new IOException("injected upload failure");
                }
            };
            assertThrows(IOException.class, () -> store.put(interrupted, failing));
            assertTrue(store.find(interrupted).isEmpty());
        }
    }

    @Test
    public void emptyContentAndCallerOwnedStream() throws Exception {
        try (var store = openStore(3)) {
            class Tracked extends ByteArrayInputStream {
                boolean closed;
                Tracked() { super(new byte[0]); }
                @Override public void close() { closed = true; }
            }
            var input = new Tracked();
            var id = BlobId.random();
            assertEquals(0, store.put(id, input).size());
            assertFalse(input.closed);
            input.close();
            try (var download = store.open(id)) {
                assertEquals(-1, download.read());
            }
        }
    }
}
