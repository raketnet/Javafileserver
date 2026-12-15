package dk.dc.riddler.postgres;

import dk.dc.riddler.core.StorageException;
import java.io.IOException;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Objects;
import java.util.UUID;

/** Persistent binding of the metadata schema to one provisioned blob namespace. */
public final class PostgresStorageNamespace {
    private final String url;
    private final String user;
    private final String password;

    public PostgresStorageNamespace(String url, String user, String password) {
        this.url = Objects.requireNonNull(url);
        this.user = Objects.requireNonNull(user);
        this.password = Objects.requireNonNull(password);
    }

    /** Explicit provisioning only. Never binds an already populated metadata schema. */
    public void initialize(UUID namespace) throws IOException {
        Objects.requireNonNull(namespace);
        try (var connection = DriverManager.getConnection(url, user, password)) {
            connection.setAutoCommit(false);
            try {
                try (var lock = connection.createStatement()) {
                    lock.execute("LOCK TABLE riddler_storage_namespace, riddler_metadata, riddler_cas_namespace, riddler_cas_blob IN EXCLUSIVE MODE");
                }
                try (var check = connection.createStatement();
                     var rows = check.executeQuery("SELECT EXISTS (SELECT 1 FROM riddler_metadata) OR EXISTS (SELECT 1 FROM riddler_cas_namespace) OR EXISTS (SELECT 1 FROM riddler_cas_blob)")) {
                    rows.next();
                    if (rows.getBoolean(1)) throw new StorageException("Cannot initialize populated metadata");
                }
                try (var insert = connection.prepareStatement("""
                        INSERT INTO riddler_storage_namespace(singleton, namespace_id) VALUES (TRUE, ?)
                        """)) {
                    insert.setObject(1, namespace);
                    insert.executeUpdate();
                }
                connection.commit();
            } catch (SQLException | IOException | RuntimeException e) {
                try { connection.rollback(); } catch (SQLException rollback) { e.addSuppressed(rollback); }
                throw e;
            }
        } catch (SQLException e) {
            throw new StorageException("Namespace initialization failed", e);
        }
    }

    /** Normal startup must only verify, never create or change a binding. */
    public void verify(UUID namespace) throws IOException {
        Objects.requireNonNull(namespace);
        try (var connection = DriverManager.getConnection(url, user, password);
             var statement = connection.prepareStatement(
                     "SELECT namespace_id FROM riddler_storage_namespace WHERE singleton = TRUE");
             var rows = statement.executeQuery()) {
            if (!rows.next() || !namespace.equals(rows.getObject(1, UUID.class))) {
                throw new StorageException("Metadata namespace missing or does not match blob root");
            }
        } catch (SQLException e) {
            throw new StorageException("Namespace verification failed", e);
        }
    }
}
