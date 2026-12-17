package dk.dc.riddler.integration;

import dk.dc.riddler.core.*;
import dk.dc.riddler.core.cas.*;
import dk.dc.riddler.filesystem.*;
import dk.dc.riddler.postgres.PostgresSharedContentRepository;
import dk.dc.riddler.service.DeduplicationCoordinator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.testcontainers.containers.PostgreSQLContainer;

import java.io.ByteArrayInputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import static org.junit.jupiter.api.Assertions.*;

class CasCrashBoundaryTest {
    @TempDir Path root;
    private static final int CRASH_EXIT = 77;

    @Test void recoverAfterPhysicalPublicationBeforeCatalogCommit() throws Exception {
        exercise("beforePublish", false, false);
    }

    @Test void recoverAfterCatalogCommitBeforeAcknowledgement() throws Exception {
        exercise("afterPublish", true, false);
    }

    @Test void recoverAfterPhysicalDeletionBeforeCleanupCommit() throws Exception {
        exercise("beforeCompleteCleanup", false, true);
    }

    @Test void recoverAfterReservationBeforeWritingBlob() throws Exception {
        exercise("afterReserve", false, false);
    }

    @Test void recoverBeforeDuplicateAttachment() throws Exception {
        exercise("beforeAttach", false, false);
    }

    @Test void recoverAfterDuplicateAttachmentBeforeAcknowledgement() throws Exception {
        exercise("afterAttach", true, true);
    }

    private void exercise(String boundary, boolean committed, boolean cleanup) throws Exception {
        boolean duplicate = boundary.endsWith("Attach");
        try (var db = new PostgreSQLContainer<>("postgres:17")) {
            db.start();
            var tenant = new TenantId(UUID.randomUUID());
            UUID survivor;
            try (var c = open(root, tenant, repository(db), null)) {
                survivor = c.save("survivor", "text/plain", new ByteArrayInputStream(new byte[]{1})).id();
            }
            Path log = root.resolve("child.log");
            var child = new ProcessBuilder(
                    Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                    "-cp", System.getProperty("surefire.test.class.path", System.getProperty("java.class.path")),
                    Child.class.getName(), root.toString(), tenant.value().toString(),
                    db.getJdbcUrl(), db.getUsername(), db.getPassword(), boundary)
                    .redirectErrorStream(true).redirectOutput(log.toFile()).start();
            try {
                assertTrue(child.waitFor(60, TimeUnit.SECONDS), "Child timeout");
                assertEquals(CRASH_EXIT, child.exitValue(), Files.readString(log));
                try (var repo = repository(db)) {
                    assertEquals(committed ? 2 : 1, repo.list(tenant, 10, 0).size());
                    assertEquals(java.util.Set.of("beforePublish", "afterReserve", "beforeAttach").contains(boundary) ? 1 : 0,
                            repo.pendingUploads(tenant).size());
                    assertEquals(cleanup ? 1 : 0, repo.pendingCleanups(tenant).size());
                }
                try (var repo = repository(db); var c = open(root, tenant, repo, null)) {
                    assertTrue(repo.pendingUploads(tenant).isEmpty());
                    assertTrue(repo.pendingCleanups(tenant).isEmpty());
                    assertEquals(committed ? 2 : 1, c.list(10, 0).size());
                    for (var file : c.list(10, 0)) {
                        try (var in = c.open(file.id())) {
                            assertArrayEquals(new byte[]{(duplicate || file.id().equals(survivor)) ? (byte) 1 : (byte) 2},
                                    in.readAllBytes());
                        }
                    }
                    assertTrue(c.find(survivor).isPresent());
                    try (var files = Files.list(root)) {
                        assertEquals(committed && !duplicate ? 2 : 1,
                                files.filter(p -> p.getFileName().toString().endsWith(".blob")).count());
                    }
                }
            } finally {
                if (child.isAlive()) {
                    child.destroyForcibly();
                    assertTrue(child.waitFor(10, TimeUnit.SECONDS));
                }
            }
        }
    }

    private static PostgresSharedContentRepository repository(PostgreSQLContainer<?> db) {
        return new PostgresSharedContentRepository(db.getJdbcUrl(), db.getUsername(), db.getPassword());
    }

    private static DeduplicationCoordinator open(Path root, TenantId tenant,
            SharedContentRepository repo, String boundary) throws Exception {
        var owner = FilesystemStorageOwnership.acquire(root);
        var blobs = new FilesystemBlobStore(root, 16);
        try {
            blobs.recoverStaging();
            SharedContentRepository port = boundary == null ? repo :
                    (SharedContentRepository) Proxy.newProxyInstance(
                            SharedContentRepository.class.getClassLoader(),
                            new Class<?>[]{SharedContentRepository.class}, (proxy, method, args) -> {
                                String name = method.getName();
                                if (("beforePublish".equals(boundary) && name.equals("publishNew"))
                                        || ("beforeCompleteCleanup".equals(boundary) && name.equals("completeCleanup"))
                                        || ("beforeAttach".equals(boundary) && name.equals("attachVerified"))) {
                                    Runtime.getRuntime().halt(CRASH_EXIT);
                                }
                                Object result;
                                try { result = method.invoke(repo, args); }
                                catch (InvocationTargetException e) { throw e.getCause(); }
                                if (("afterPublish".equals(boundary) && name.equals("publishNew"))
                                        || ("afterReserve".equals(boundary) && name.equals("reserve"))
                                        || ("afterAttach".equals(boundary) && name.equals("attachVerified"))) {
                                    Runtime.getRuntime().halt(CRASH_EXIT);
                                }
                                return result;
                            });
            return DeduplicationCoordinator.recoverAndOpen(tenant, port, blobs, owner, 16);
        } catch (Exception | Error failure) {
            try { blobs.close(); } finally { try { repo.close(); } finally { owner.close(); } }
            throw failure;
        }
    }

    public static class Child {
        public static void main(String[] args) throws Exception {
            var root = Path.of(args[0]);
            var tenant = new TenantId(UUID.fromString(args[1]));
            var repo = new PostgresSharedContentRepository(args[2], args[3], args[4]);
            try (var c = open(root, tenant, repo, args[5])) {
                var file = c.save("candidate", "text/plain", new ByteArrayInputStream(new byte[]{args[5].endsWith("Attach") ? (byte) 1 : (byte) 2}));
                if ("beforeCompleteCleanup".equals(args[5])) {
                    if (!c.delete(file.id())) throw new AssertionError("Delete failed");
                    c.retryCleanup();
                }
            }
            throw new AssertionError("Crash boundary was not reached");
        }
    }
}
