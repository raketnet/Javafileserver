package dk.dc.riddler.integration;

import dk.dc.riddler.composed.*;
import dk.dc.riddler.core.*;
import dk.dc.riddler.core.cas.*;
import dk.dc.riddler.postgres.PostgresSharedContentRepository;
import dk.dc.riddler.spi.StorageConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.ByteArrayInputStream;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
class CasMigrationCommandTest {
    @Container final PostgreSQLContainer<?> targetDb = new PostgreSQLContainer<>("postgres:17");
    @TempDir Path temp;

    @Test void copiesAndResumesWithPreservedMetadataAndDeduplication() throws Exception {
        try (var sourceDb = new PostgreSQLContainer<>("postgres:17")) {
            sourceDb.start();
            var sourceRoot = temp.resolve("source");
            var targetRoot = temp.resolve("target");
            var source = new StorageConfiguration(Map.of(
                    "STORAGE_PATH",sourceRoot.toString(),"DB_URL",sourceDb.getJdbcUrl(),
                    "DB_USER",sourceDb.getUsername(),"DB_PASSWORD",sourceDb.getPassword(),
                    "COMPOSED_SINGLE_HOST","true"));
            ComposedStorageProvider.initialize(source);
            FileRecord first, second;
            try (var s = new ComposedStorageProvider().open(source)) {
                first = s.save("first","text/plain",new ByteArrayInputStream(new byte[]{1,2}));
                second = s.save("second","application/octet-stream",new ByteArrayInputStream(new byte[]{1,2}));
            }
            var tenant = new TenantId(UUID.randomUUID());
            var env = new HashMap<>(Map.ofEntries(
                    Map.entry("STORAGE_PATH",targetRoot.toString()),
                    Map.entry("DB_URL",targetDb.getJdbcUrl()),Map.entry("DB_USER",targetDb.getUsername()),
                    Map.entry("DB_PASSWORD",targetDb.getPassword()),Map.entry("CAS_SINGLE_HOST","true"),
                    Map.entry("CAS_TENANT_ID",tenant.value().toString()),
                    Map.entry("SOURCE_STORAGE_PATH",sourceRoot.toString()),
                    Map.entry("SOURCE_DB_URL",sourceDb.getJdbcUrl()),Map.entry("SOURCE_DB_USER",sourceDb.getUsername()),
                    Map.entry("SOURCE_DB_PASSWORD",sourceDb.getPassword()),Map.entry("MIGRATION_PAGE_SIZE","1")));
            var target = new StorageConfiguration(env);
            CasStorageProvider.initialize(target);
            assertThrows(IllegalArgumentException.class,()->CasMigrationCommand.copy(env));
            env.put("MIGRATION_OFFLINE_SNAPSHOT","true");
            // Simulate a durable reservation left behind by a previous interrupted import.
            try (var r = new PostgresSharedContentRepository(targetDb.getJdbcUrl(),targetDb.getUsername(),targetDb.getPassword())) {
                r.reserve(new CandidateUpload(tenant,UUID.randomUUID(),first.id(),BlobId.random(),
                        first.name(),first.contentType(),first.createdAt()));
            }
            assertEquals(2,CasMigrationCommand.copy(env));
            assertEquals(2,CasMigrationCommand.copy(env));
            try (var r = new PostgresSharedContentRepository(targetDb.getJdbcUrl(),targetDb.getUsername(),targetDb.getPassword())) {
                assertEquals(first,r.find(tenant,first.id()).orElseThrow().toFileRecord());
                assertEquals(second,r.find(tenant,second.id()).orElseThrow().toFileRecord());
                assertEquals(r.find(tenant,first.id()).orElseThrow().reference(),
                        r.find(tenant,second.id()).orElseThrow().reference());
                assertTrue(r.pendingUploads(tenant).isEmpty());
                assertTrue(r.pendingCleanups(tenant).isEmpty());
            }
            try (var files = Files.list(targetRoot)) {
                assertEquals(1,files.filter(p->p.getFileName().toString().endsWith(".blob")).count());
            }
            try (var s = new CasStorageProvider().open(target); var in = s.open(first.id())) {
                assertArrayEquals(new byte[]{1,2},in.readAllBytes());
                assertEquals(2,s.list(10,0).size());
            }
            try (var s = new ComposedStorageProvider().open(source)) {
                assertEquals(2,s.list(10,0).size());
            }
            env.put("SOURCE_STORAGE_PATH",targetRoot.toString());
            assertThrows(IllegalArgumentException.class,()->CasMigrationCommand.copy(env));
        }
    }
}
