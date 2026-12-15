package dk.dc.riddler.postgres;

import dk.dc.riddler.core.StoredFileNotFoundException;
import dk.dc.riddler.core.UploadTooLargeException;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.ByteArrayInputStream;
import java.sql.DriverManager;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
class PostgresStorageTest {
    @Container
    static final PostgreSQLContainer<?> DATABASE = new PostgreSQLContainer<>("postgres:17");
    @Test
    void migratesLegacyDataAndEnforcesStorageContract() throws Exception {
        String url = DATABASE.getJdbcUrl();
        String user = DATABASE.getUsername();
        String password = DATABASE.getPassword();
        UUID legacy = UUID.randomUUID();
        byte[] content = {1, 2, 3};
        String checksum = "039058c6f2c0cb492c533b0a4d14ef77cc0f78abccced5287d84a1a2011cfb81";
        Flyway.configure().dataSource(url, user, password)
                .locations("classpath:db/migration").target("1").load().migrate();
        try (var connection = DriverManager.getConnection(url, user, password);
             var statement = connection.prepareStatement(
                     "INSERT INTO files(id,name,content_type,data) VALUES(?,?,?,?)")) {
            statement.setObject(1, legacy);
            statement.setString(2, "legacy.bin");
            statement.setString(3, "application/octet-stream");
            statement.setBytes(4, content);
            statement.executeUpdate();
        }
        try (var storage = new PostgresStorage(url, user, password, 3)) {
            var old = storage.find(legacy).orElseThrow();
            assertEquals(3, old.size());
            assertEquals(checksum, old.checksum());
            var file = storage.save("new.bin", null, new ByteArrayInputStream(content));
            assertEquals(checksum, file.checksum());
            assertEquals(3, file.size());
            assertEquals(file, storage.find(file.id()).orElseThrow());
            try (var stream = storage.open(file.id())) {
                assertArrayEquals(content, stream.readAllBytes());
            }
            assertThrows(UploadTooLargeException.class,
                    () -> storage.save("large.bin", null, new ByteArrayInputStream(new byte[4])));
            assertTrue(storage.list(100, 0).contains(file));
            assertTrue(storage.delete(file.id()));
            assertFalse(storage.delete(file.id()));
            assertThrows(StoredFileNotFoundException.class, () -> storage.open(file.id()));
            assertTrue(storage.delete(legacy));
        }
    }
}
