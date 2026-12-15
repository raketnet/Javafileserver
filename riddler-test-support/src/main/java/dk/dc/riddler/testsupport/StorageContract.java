package dk.dc.riddler.testsupport;

import dk.dc.riddler.core.FileStorage;
import dk.dc.riddler.core.StoredFileNotFoundException;
import dk.dc.riddler.core.UploadTooLargeException;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Extend in each adapter's test suite. Each invocation must open isolated empty storage. */
public abstract class StorageContract {
    protected abstract FileStorage openStorage(long maxBytes) throws Exception;

    @Test
    public void roundTripAndMetadata() throws Exception {
        byte[] bytes = {1, 2, 3};
        try (var storage = openStorage(3)) {
            var record = storage.save("folder/test.bin", "application/octet-stream",
                    new ByteArrayInputStream(bytes));
            assertEquals("test.bin", record.name());
            assertEquals(3, record.size());
            assertEquals("039058c6f2c0cb492c533b0a4d14ef77cc0f78abccced5287d84a1a2011cfb81",
                    record.checksum());
            assertEquals(record, storage.find(record.id()).orElseThrow());
            try (var content = storage.open(record.id())) {
                assertArrayEquals(bytes, content.readAllBytes());
            }
            assertEquals(1, storage.list(10, 0).size());
            assertTrue(storage.delete(record.id()));
            assertFalse(storage.delete(record.id()));
            assertTrue(storage.find(record.id()).isEmpty());
            assertThrows(StoredFileNotFoundException.class, () -> storage.open(record.id()));
        }
    }

    @Test
    public void rejectsOversizeWithoutPublishing() throws Exception {
        try (var storage = openStorage(3)) {
            assertThrows(UploadTooLargeException.class,
                    () -> storage.save("large.bin", null, new ByteArrayInputStream(new byte[4])));
            assertTrue(storage.list(10, 0).isEmpty());
        }
    }

    @Test
    public void supportsEmptyContentAndPagination() throws Exception {
        try (var storage = openStorage(3)) {
            var first = storage.save("empty.bin", null, new ByteArrayInputStream(new byte[0]));
            var second = storage.save("other.bin", null, new ByteArrayInputStream(new byte[1]));
            assertEquals(0, first.size());
            assertNotEquals(first.id(), second.id());
            assertEquals(1, storage.list(1, 0).size());
            assertEquals(1, storage.list(1, 1).size());
            assertNotEquals(storage.list(1, 0), storage.list(1, 1));
            assertTrue(storage.list(1, 2).isEmpty());
        }
    }

    @Test
    public void missingFileAndCallerOwnedUploadStream() throws Exception {
        try (var storage = openStorage(3)) {
            UUID missing = UUID.randomUUID();
            assertTrue(storage.find(missing).isEmpty());
            assertFalse(storage.delete(missing));
            assertThrows(StoredFileNotFoundException.class, () -> storage.open(missing));
            class TrackedStream extends ByteArrayInputStream {
                boolean closed;
                TrackedStream() { super(new byte[]{1}); }
                @Override public void close() throws IOException { closed = true; super.close(); }
            }
            var input = new TrackedStream();
            storage.save("test.bin", null, input);
            assertFalse(input.closed);
            input.close();
        }
    }
}
