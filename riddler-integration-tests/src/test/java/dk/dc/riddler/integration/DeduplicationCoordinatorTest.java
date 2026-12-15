package dk.dc.riddler.integration;

import dk.dc.riddler.core.*;
import dk.dc.riddler.core.cas.*;
import dk.dc.riddler.filesystem.*;
import dk.dc.riddler.postgres.PostgresSharedContentRepository;
import dk.dc.riddler.service.DeduplicationCoordinator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
class DeduplicationCoordinatorTest {
    @Container final PostgreSQLContainer<?> db = new PostgreSQLContainer<>("postgres:17");
    @TempDir Path root;
    private final TenantId tenant = new TenantId(UUID.randomUUID());

    private PostgresSharedContentRepository repository() {
        return new PostgresSharedContentRepository(db.getJdbcUrl(),db.getUsername(),db.getPassword());
    }

    private DeduplicationCoordinator open() throws Exception {
        var owner = FilesystemStorageOwnership.acquire(root);
        PostgresSharedContentRepository repo = null;
        FilesystemBlobStore blobs = null;
        try {
            repo = repository();
            blobs = new FilesystemBlobStore(root, 16);
            blobs.recoverStaging();
            return DeduplicationCoordinator.recoverAndOpen(tenant,repo,blobs,owner,16);
        } catch (Exception | Error failure) {
            if (blobs != null) try { blobs.close(); } catch (Exception e) { failure.addSuppressed(e); }
            if (repo != null) try { repo.close(); } catch (Exception e) { failure.addSuppressed(e); }
            try { owner.close(); } catch (Exception e) { failure.addSuppressed(e); }
            throw failure;
        }
    }

    private FileRecord save(DeduplicationCoordinator c, byte... bytes) throws Exception {
        return c.save("test","text/plain",new ByteArrayInputStream(bytes));
    }

    private long physicalCount() throws Exception {
        try (var files = Files.list(root)) {
            return files.filter(p -> p.getFileName().toString().endsWith(".blob")).count();
        }
    }

    @Test void identicalContentSharesPhysicalGenerationAndReadersProtectIt() throws Exception {
        try (var c = open()) {
            var a = save(c,(byte)1,(byte)2);
            var b = save(c,(byte)1,(byte)2);
            assertNotEquals(a.id(),b.id());
            try (var r = repository()) {
                assertEquals(r.find(tenant,a.id()).orElseThrow().reference(),
                        r.find(tenant,b.id()).orElseThrow().reference());
            }
            c.retryCleanup();
            assertEquals(1,physicalCount());
            try (var reader = c.open(a.id())) {
                assertTrue(c.delete(a.id()));
                assertTrue(c.delete(b.id()));
                c.retryCleanup();
                assertEquals(1,physicalCount());
                assertThrows(java.io.IOException.class,c::close);
                assertArrayEquals(new byte[]{1,2},reader.readAllBytes());
            }
            c.retryCleanup();
            assertEquals(0,physicalCount());
        }
    }

    @Test void emptyContentAndRestartCleanup() throws Exception {
        UUID id;
        try (var c = open()) {
            id = save(c).id();
            save(c);
            assertEquals(2,physicalCount());
        }
        try (var c = open()) {
            assertEquals(1,physicalCount());
            assertEquals(2,c.list(10,0).size());
            try (var stream = c.open(id)) { assertEquals(-1,stream.read()); }
        }
    }

    @Test void differentContentAndCorruptionDoNotAttach() throws Exception {
        try (var c = open()) {
            var first = save(c,(byte)1);
            save(c,(byte)2);
            BlobId physical;
            try (var r = repository()) {
                physical = r.find(tenant,first.id()).orElseThrow().reference().blob().id();
            }
            Files.write(root.resolve(physical.value()+".blob"),new byte[]{9});
            assertThrows(StorageException.class,() -> save(c,(byte)1));
            assertEquals(2,c.list(10,0).size());
            c.retryCleanup();
            assertEquals(2,physicalCount());
        }
    }
}
