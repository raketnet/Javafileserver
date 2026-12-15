package dk.dc.riddler.filesystem;

import dk.dc.riddler.core.BlobId;
import dk.dc.riddler.core.BlobStore;
import dk.dc.riddler.testsupport.BlobStoreContract;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class FilesystemBlobStoreTest extends BlobStoreContract {
    @TempDir Path root;

    @Override
    protected BlobStore openStore(long maxBytes) throws Exception {
        return new FilesystemBlobStore(root, maxBytes);
    }

    @Test
    void survivesReopenAndRecoversStaging() throws Exception {
        var id = BlobId.random();
        try (var store = new FilesystemBlobStore(root, 3)) {
            store.put(id, new ByteArrayInputStream(new byte[]{1, 2, 3}));
        }
        Path abandoned = Files.write(root.resolve(".staging-abandoned.tmp"), new byte[]{9});
        try (var store = new FilesystemBlobStore(root, 3)) {
            store.recoverStaging();
            assertFalse(Files.exists(abandoned));
            assertEquals(3, store.find(id).orElseThrow().size());
        }
    }

    @Test
    void concurrentPublicationNeverOverwrites() throws Exception {
        var id = BlobId.random();
        try (var store = new FilesystemBlobStore(root, 3);
             var executor = Executors.newFixedThreadPool(2)) {
            var start = new CountDownLatch(1);
            var first = executor.submit(() -> {
                start.await();
                try { store.put(id, new ByteArrayInputStream(new byte[]{1})); return true; }
                catch (java.nio.file.FileAlreadyExistsException e) { return false; }
            });
            var second = executor.submit(() -> {
                start.await();
                try { store.put(id, new ByteArrayInputStream(new byte[]{2})); return true; }
                catch (java.nio.file.FileAlreadyExistsException e) { return false; }
            });
            start.countDown();
            boolean a = first.get(10, TimeUnit.SECONDS);
            boolean b = second.get(10, TimeUnit.SECONDS);
            assertNotEquals(a, b);
            try (var input = store.open(id)) {
                assertArrayEquals(new byte[]{(byte) (a ? 1 : 2)}, input.readAllBytes());
            }
        }
    }
}
