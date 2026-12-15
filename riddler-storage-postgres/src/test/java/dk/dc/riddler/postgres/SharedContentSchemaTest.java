package dk.dc.riddler.postgres;

import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
class SharedContentSchemaTest {
    @Container
    final PostgreSQLContainer<?> database = new PostgreSQLContainer<>("postgres:17");

    private static final String HASH = "a".repeat(64);

    private Connection connect() throws Exception {
        try (var migrated = new PostgresMetadataRepository(database.getJdbcUrl(),
                database.getUsername(), database.getPassword())) {
            // Run the same Flyway migration chain as the actual provider.
        }
        return DriverManager.getConnection(database.getJdbcUrl(), database.getUsername(), database.getPassword());
    }

    private void execute(Connection connection, String sql, Object... values) throws SQLException {
        try (var statement = connection.prepareStatement(sql)) {
            for (int i = 0; i < values.length; i++) statement.setObject(i + 1, values[i]);
            statement.executeUpdate();
        }
    }

    private UUID blob(Connection c, UUID tenant, String state) throws SQLException {
        UUID id = UUID.randomUUID();
        execute(c, "INSERT INTO riddler_cas_blob(blob_id,tenant_id,state,size_bytes,checksum) VALUES (?,?,?,?,?)",
                id, tenant, state, 3L, HASH);
        return id;
    }

    private void activate(Connection c, UUID tenant, UUID blob) throws SQLException {
        execute(c, "INSERT INTO riddler_cas_active(tenant_id,checksum,size_bytes,blob_id) VALUES (?,?,?,?)",
                tenant, HASH, 3L, blob);
    }

    private UUID receipt(Connection c, UUID tenant, UUID candidate, UUID winner) throws SQLException {
        UUID file = UUID.randomUUID();
        execute(c, """
                INSERT INTO riddler_cas_operation(operation_id,tenant_id,file_id,candidate_id,name,content_type,
                  created_at,state,published_blob_id)
                VALUES (?,?,?,?, 'file','text/plain',now(),'PUBLISHED',?)
                """, UUID.randomUUID(), tenant, file, candidate, winner);
        return file;
    }

    private void reference(Connection c, UUID tenant, UUID file, UUID blob) throws SQLException {
        execute(c, "INSERT INTO riddler_cas_reference(tenant_id,file_id,blob_id) VALUES (?,?,?)",
                tenant, file, blob);
    }

    @Test void uniqueContentAddressIsTenantScopedAndMustMatchActiveDescriptor() throws Exception {
        try (var c = connect()) {
            UUID first = UUID.randomUUID(), second = UUID.randomUUID();
            UUID winner = blob(c, first, "ACTIVE");
            activate(c, first, winner);
            UUID duplicate = blob(c, first, "ACTIVE");
            assertThrows(SQLException.class, () -> activate(c, first, duplicate));
            UUID other = blob(c, second, "ACTIVE");
            activate(c, second, other);
            UUID candidate = blob(c, first, "CANDIDATE");
            assertThrows(SQLException.class, () -> activate(c, second, candidate));
            assertThrows(SQLException.class, () -> execute(c,
                    "INSERT INTO riddler_cas_active(tenant_id,checksum,size_bytes,blob_id) VALUES (?,?,?,?)",
                    first, "b".repeat(64), 3L, candidate));
        }
    }

    @Test void sharedReferencesPreventRetirementUntilLastReferenceRemoved() throws Exception {
        try (var c = connect()) {
            UUID tenant = UUID.randomUUID();
            UUID winner = blob(c, tenant, "ACTIVE");
            activate(c, tenant, winner);
            UUID first = receipt(c, tenant, winner, winner);
            UUID unused = blob(c, tenant, "RETIRED");
            UUID second = receipt(c, tenant, unused, winner);
            reference(c, tenant, first, winner);
            reference(c, tenant, second, winner);
            assertThrows(SQLException.class, () -> execute(c,
                    "DELETE FROM riddler_cas_active WHERE blob_id=?", winner));
            execute(c, "DELETE FROM riddler_cas_reference WHERE file_id=?", first);
            assertThrows(SQLException.class, () -> execute(c,
                    "DELETE FROM riddler_cas_active WHERE blob_id=?", winner));
            assertThrows(SQLException.class, () -> execute(c,
                    "UPDATE riddler_cas_blob SET state='RETIRED' WHERE blob_id=?", winner));
            execute(c, "DELETE FROM riddler_cas_reference WHERE file_id=?", second);
            execute(c, "DELETE FROM riddler_cas_active WHERE blob_id=?", winner);
            execute(c, "UPDATE riddler_cas_blob SET state='RETIRED' WHERE blob_id=?", winner);
            execute(c, "UPDATE riddler_cas_blob SET state='CLEANED' WHERE blob_id=?", winner);
            assertThrows(SQLException.class, () -> execute(c,
                    "INSERT INTO riddler_cas_blob(blob_id,tenant_id,state) VALUES (?,?,'CANDIDATE')", winner, tenant));
            UUID replacement = blob(c, tenant, "ACTIVE");
            activate(c, tenant, replacement);
            assertNotEquals(winner, replacement);
        }
    }

    @Test void crossTenantAndMismatchedReceiptReferencesAreRejected() throws Exception {
        try (var c = connect()) {
            UUID tenant = UUID.randomUUID(), other = UUID.randomUUID();
            UUID winner = blob(c, tenant, "ACTIVE");
            activate(c, tenant, winner);
            UUID otherBlob = blob(c, other, "ACTIVE");
            activate(c, other, otherBlob);
            UUID file = receipt(c, tenant, winner, winner);
            assertThrows(SQLException.class, () -> reference(c, other, file, otherBlob));
            assertThrows(SQLException.class, () -> reference(c, tenant, file, otherBlob));
            assertThrows(SQLException.class, () -> receipt(c, tenant, blob(c, tenant, "CANDIDATE"), otherBlob));
            reference(c, tenant, file, winner);
        }
    }
}
