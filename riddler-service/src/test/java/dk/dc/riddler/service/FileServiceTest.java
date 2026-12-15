package dk.dc.riddler.service;

import dk.dc.riddler.core.*;
import org.junit.jupiter.api.Test;
import java.io.*;
import java.time.Instant;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class FileServiceTest {
    private static final UUID ID = UUID.randomUUID();

    private static final class FakeStorage implements FileStorage {
        FileRecord record;
        byte[] bytes;
        int limit;
        int offset;
        boolean closed;

        public FileRecord save(String name, String type, InputStream in) throws IOException {
            byte[] data = in.readAllBytes();
            bytes = data;
            return record = new FileRecord(ID, name, type, data.length, "checksum", Instant.now());
        }
        public Optional<FileRecord> find(UUID id) {
            return ID.equals(id) ? Optional.ofNullable(record) : Optional.empty();
        }
        public List<FileRecord> list(int limit, int offset) {
            this.limit = limit;
            this.offset = offset;
            return record == null ? List.of() : List.of(record);
        }
        public InputStream open(UUID id) throws IOException {
            if (find(id).isEmpty()) throw new StoredFileNotFoundException(id);
            return new ByteArrayInputStream(bytes) {
                @Override public void close() { closed = true; }
            };
        }
        public boolean delete(UUID id) {
            if (find(id).isEmpty()) return false;
            record = null;
            return true;
        }
    }

    @Test void uploadDownloadAndDelete() throws Exception {
        var storage = new FakeStorage();
        var service = new FileService(storage, 3);
        byte[] bytes = {1, 2, 3};
        var record = service.upload(new UploadRequest("folder/test.bin", null, new ByteArrayInputStream(bytes)));
        assertEquals("test.bin", record.name());
        assertEquals("application/octet-stream", record.contentType());
        try (var download = service.download(ID)) {
            assertEquals(record, download.metadata());
            assertArrayEquals(bytes, download.content().readAllBytes());
        }
        assertTrue(storage.closed);
        assertTrue(service.delete(ID));
        assertThrows(StoredFileNotFoundException.class, () -> service.download(ID));
    }

    @Test void enforcesPolicyEvenForThirdPartyStorage() {
        var storage = new FakeStorage();
        var service = new FileService(storage, 3);
        assertThrows(UploadTooLargeException.class,
                () -> service.upload(new UploadRequest("test.bin", null, new ByteArrayInputStream(new byte[4]))));
        assertNull(storage.record);
    }

    @Test void normalizesPagination() throws Exception {
        var storage = new FakeStorage();
        var service = new FileService(storage, 3);
        service.list(1000, -1);
        assertEquals(100, storage.limit);
        assertEquals(0, storage.offset);
    }
}
