package dk.dc.riddler.filesystem;

import dk.dc.riddler.core.StorageException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class FilesystemStorageOwnershipTest {
    @TempDir Path root;

    @Test void rejectsSecondOwnerAndReleasesOnClose() throws Exception {
        var owner = FilesystemStorageOwnership.acquire(root);
        try (owner) {
            owner.ensureHeld();
            assertThrows(StorageException.class, () -> FilesystemStorageOwnership.acquire(root));
        }
        assertThrows(StorageException.class, owner::ensureHeld);
        assertTrue(Files.exists(root.resolve(".riddler-owner.lock")));
        try (var next = FilesystemStorageOwnership.acquire(root)) {
            next.ensureHeld();
        }
    }

    @Test void rejectsOtherProcessWhileOwned() throws Exception {
        try (var owner = FilesystemStorageOwnership.acquire(root)) {
            assertThrows(StorageException.class, () -> FilesystemStorageOwnership.acquire(root));
            assertEquals(2, contender());
        }
        assertEquals(0, contender());
    }

    private int contender() throws Exception {
        var process = new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp", System.getProperty("java.class.path"),
                Contender.class.getName(), root.toString()).redirectErrorStream(true).start();
        try {
            assertTrue(process.waitFor(15, TimeUnit.SECONDS), "Lock contender timed out");
            return process.exitValue();
        } finally {
            if (process.isAlive()) process.destroyForcibly();
        }
    }

    public static class Contender {
        public static void main(String[] args) throws Exception {
            try (var owner = FilesystemStorageOwnership.acquire(Path.of(args[0]))) {
                owner.ensureHeld();
            } catch (StorageException e) {
                System.exit(2);
            }
        }
    }
}
