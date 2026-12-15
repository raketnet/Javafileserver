package dk.dc.riddler.integration;

import dk.dc.riddler.composed.ComposedStorageProvider;
import dk.dc.riddler.composed.LegacyMigrationCommand;
import dk.dc.riddler.filesystem.FilesystemStorage;
import dk.dc.riddler.spi.StorageConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.ByteArrayInputStream;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
class LegacyMigrationCommandTest {
    @Container
    final PostgreSQLContainer<?> database = new PostgreSQLContainer<>("postgres:17");
    @TempDir Path temp;

    @Test void offlineCopyAndResumeThroughCommand() throws Exception {
        Path source = temp.resolve("source");
        Path target = temp.resolve("target");
        var env = new HashMap<>(Map.of(
                "STORAGE_PATH", target.toString(), "DB_URL", database.getJdbcUrl(),
                "DB_USER", database.getUsername(), "DB_PASSWORD", database.getPassword(),
                "COMPOSED_SINGLE_HOST", "true", "SOURCE_STORAGE_TYPE", "filesystem",
                "SOURCE_STORAGE_PATH", source.toString(), "MIGRATION_PAGE_SIZE", "1"));
        java.util.UUID id;
        try (var legacy = new FilesystemStorage(source)) {
            id = legacy.save("test", "text/plain", new ByteArrayInputStream(new byte[]{1, 2})).id();
        }
        ComposedStorageProvider.initialize(new StorageConfiguration(env));
        assertThrows(IllegalArgumentException.class, () -> LegacyMigrationCommand.copy(env));
        env.put("MIGRATION_OFFLINE_SNAPSHOT", "true");
        assertEquals(1, LegacyMigrationCommand.copy(env));
        assertEquals(1, LegacyMigrationCommand.copy(env));
        try (var storage = new ComposedStorageProvider().open(new StorageConfiguration(env));
             var input = storage.open(id)) {
            assertArrayEquals(new byte[]{1, 2}, input.readAllBytes());
        }
        env.put("SOURCE_STORAGE_PATH", target.toString());
        assertThrows(IllegalArgumentException.class, () -> LegacyMigrationCommand.copy(env));
    }

    @Test void postgresSnapshotCopiesAndResumes() throws Exception {
        try (var sourceDb = new PostgreSQLContainer<>("postgres:17")) {
            sourceDb.start();
            java.util.UUID id;
            try (var source = new dk.dc.riddler.postgres.PostgresStorage(
                    sourceDb.getJdbcUrl(), sourceDb.getUsername(), sourceDb.getPassword())) {
                id = source.save("legacy", "text/plain", new ByteArrayInputStream(new byte[]{4, 5})).id();
            }
            var env = new HashMap<>(Map.ofEntries(
                    Map.entry("STORAGE_PATH", temp.resolve("target").toString()),
                    Map.entry("DB_URL", database.getJdbcUrl()), Map.entry("DB_USER", database.getUsername()),
                    Map.entry("DB_PASSWORD", database.getPassword()), Map.entry("COMPOSED_SINGLE_HOST", "true"),
                    Map.entry("SOURCE_STORAGE_TYPE", "postgres"), Map.entry("SOURCE_DB_URL", sourceDb.getJdbcUrl()),
                    Map.entry("SOURCE_DB_USER", sourceDb.getUsername()), Map.entry("SOURCE_DB_PASSWORD", sourceDb.getPassword()),
                    Map.entry("MIGRATION_OFFLINE_SNAPSHOT", "true")));
            ComposedStorageProvider.initialize(new StorageConfiguration(env));
            assertEquals(1, LegacyMigrationCommand.copy(env));
            assertEquals(1, LegacyMigrationCommand.copy(env));
            try (var storage = new ComposedStorageProvider().open(new StorageConfiguration(env));
                 var input = storage.open(id)) {
                assertArrayEquals(new byte[]{4, 5}, input.readAllBytes());
            }
            try (var source = new dk.dc.riddler.postgres.PostgresStorage(
                    sourceDb.getJdbcUrl(), sourceDb.getUsername(), sourceDb.getPassword())) {
                assertTrue(source.find(id).isPresent());
            }
        }
    }

    @Test void rejectsSameDatabaseUrlBeforeOpeningStores() {
        var env = Map.of("MIGRATION_OFFLINE_SNAPSHOT", "true", "SOURCE_STORAGE_TYPE", "postgres",
                "SOURCE_DB_URL", database.getJdbcUrl(), "DB_URL", database.getJdbcUrl());
        assertThrows(IllegalArgumentException.class, () -> LegacyMigrationCommand.copy(env));
    }
}
