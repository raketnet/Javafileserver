package dk.dc.riddler.postgres;

import dk.dc.riddler.core.*;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.flywaydb.core.Flyway;

import java.io.IOException;
import java.sql.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Durable metadata state machine. Each transition is a single atomic SQL statement,
 * or a row-locked transaction when the existing state must be inspected.
 * Exclusive coordinator ownership is enforced outside this repository.
 */
public final class PostgresMetadataRepository implements TransactionalMetadataRepository {
    private static final String PENDING = "UPLOAD_PENDING";
    private static final String PUBLISHED = "PUBLISHED";
    private static final String CLEANUP = "CLEANUP_PENDING";
    private final HikariDataSource dataSource;

    public PostgresMetadataRepository(String url, String user, String password) {
        var config = new HikariConfig();
        config.setJdbcUrl(url);
        config.setUsername(user);
        config.setPassword(password);
        config.setMaximumPoolSize(10);
        config.setPoolName("riddler-metadata");
        dataSource = new HikariDataSource(config);
        try {
            Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();
        } catch (RuntimeException e) {
            dataSource.close();
            throw e;
        }
    }

    @FunctionalInterface
    private interface Binder {
        void bind(PreparedStatement statement) throws SQLException;
    }

    @FunctionalInterface
    private interface Mapper<T> {
        T map(ResultSet row) throws SQLException;
    }

    private <T> List<T> query(String sql, Binder binder, Mapper<T> mapper) throws IOException {
        try (var connection = dataSource.getConnection();
             var statement = connection.prepareStatement(sql)) {
            binder.bind(statement);
            try (var rows = statement.executeQuery()) {
                var result = new ArrayList<T>();
                while (rows.next()) result.add(mapper.map(rows));
                return List.copyOf(result);
            }
        } catch (SQLException e) {
            throw new StorageException("Metadata operation failed", e);
        }
    }

    private int update(String sql, Binder binder) throws IOException {
        try (var connection = dataSource.getConnection();
             var statement = connection.prepareStatement(sql)) {
            binder.bind(statement);
            return statement.executeUpdate();
        } catch (SQLException e) {
            throw new StorageException("Metadata mutation failed; outcome may be unknown", e);
        }
    }

    private static UploadIntent upload(ResultSet row) throws SQLException {
        return new UploadIntent(row.getObject("file_id", UUID.class),
                new BlobId(row.getObject("blob_id", UUID.class)), row.getString("name"),
                row.getString("content_type"), row.getTimestamp("created_at").toInstant());
    }

    private static CleanupIntent cleanup(ResultSet row) throws SQLException {
        return new CleanupIntent(row.getObject("file_id", UUID.class),
                new BlobId(row.getObject("blob_id", UUID.class)));
    }

    private static FileMetadata metadata(ResultSet row) throws SQLException {
        var intent = upload(row);
        return intent.metadata(new BlobDescriptor(intent.blobId(),
                row.getLong("size_bytes"), row.getString("checksum")));
    }

    @Override
    public void beginUpload(UploadIntent intent) throws IOException {
        update("""
                INSERT INTO riddler_metadata(file_id, blob_id, state, name, content_type, created_at)
                VALUES (?, ?, 'UPLOAD_PENDING', ?, ?, ?)
                """, s -> {
            s.setObject(1, intent.fileId());
            s.setObject(2, intent.blobId().value());
            s.setString(3, intent.name());
            s.setString(4, intent.contentType());
            s.setTimestamp(5, Timestamp.from(intent.createdAt()));
        });
    }

    @Override
    public FileMetadata publishUpload(UUID id, BlobDescriptor descriptor) throws IOException {
        return query("""
                UPDATE riddler_metadata SET state = 'PUBLISHED', size_bytes = ?, checksum = ?
                WHERE file_id = ? AND blob_id = ? AND state = 'UPLOAD_PENDING' RETURNING *
                """, s -> {
            s.setLong(1, descriptor.size());
            s.setString(2, descriptor.checksum());
            s.setObject(3, id);
            s.setObject(4, descriptor.id().value());
        }, PostgresMetadataRepository::metadata).stream().findFirst()
                .orElseThrow(() -> new StorageException("Missing or mismatched upload reservation"));
    }

    @Override
    public Optional<CleanupIntent> abandonUpload(UUID id) throws IOException {
        return query("""
                UPDATE riddler_metadata SET state = 'CLEANUP_PENDING'
                WHERE file_id = ? AND state = 'UPLOAD_PENDING' RETURNING *
                """, s -> s.setObject(1, id), PostgresMetadataRepository::cleanup).stream().findFirst();
    }

    @Override
    public Optional<CleanupIntent> beginDelete(UUID id) throws IOException {
        // Updating an already pending cleanup is harmless and returns the same obligation.
        return query("""
                UPDATE riddler_metadata SET state = 'CLEANUP_PENDING'
                WHERE file_id = ? AND state IN ('PUBLISHED', 'CLEANUP_PENDING') RETURNING *
                """, s -> s.setObject(1, id), PostgresMetadataRepository::cleanup).stream().findFirst();
    }

    @Override
    public void completeCleanup(CleanupIntent intent) throws IOException {
        try (var connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try {
                try (var lock = connection.prepareStatement("""
                        SELECT blob_id, state FROM riddler_metadata WHERE file_id = ? FOR UPDATE
                        """)) {
                    lock.setObject(1, intent.fileId());
                    try (var rows = lock.executeQuery()) {
                        if (rows.next()) {
                            if (!CLEANUP.equals(rows.getString("state"))
                                    || !intent.blobId().value().equals(rows.getObject("blob_id", UUID.class))) {
                                throw new StorageException("Cleanup identity or state mismatch");
                            }
                            try (var delete = connection.prepareStatement(
                                    "DELETE FROM riddler_metadata WHERE file_id = ?")) {
                                delete.setObject(1, intent.fileId());
                                delete.executeUpdate();
                            }
                        }
                    }
                }
                connection.commit();
            } catch (SQLException | IOException | RuntimeException e) {
                try { connection.rollback(); } catch (SQLException rollback) { e.addSuppressed(rollback); }
                throw e;
            }
        } catch (SQLException e) {
            throw new StorageException("Cleanup acknowledgement failed; outcome may be unknown", e);
        }
    }

    @Override
    public Optional<FileMetadata> find(UUID id) throws IOException {
        return query("SELECT * FROM riddler_metadata WHERE file_id = ? AND state = ?",
                s -> { s.setObject(1, id); s.setString(2, PUBLISHED); },
                PostgresMetadataRepository::metadata).stream().findFirst();
    }

    @Override
    public List<FileMetadata> list(int limit, int offset) throws IOException {
        if (limit < 0 || offset < 0) throw new IllegalArgumentException("Invalid pagination");
        return query("""
                SELECT * FROM riddler_metadata WHERE state = 'PUBLISHED'
                ORDER BY created_at DESC, file_id LIMIT ? OFFSET ?
                """, s -> { s.setInt(1, limit); s.setInt(2, offset); },
                PostgresMetadataRepository::metadata);
    }

    @Override
    public Optional<UploadIntent> pendingUpload(UUID id) throws IOException {
        return query("SELECT * FROM riddler_metadata WHERE file_id = ? AND state = ?",
                s -> { s.setObject(1, id); s.setString(2, PENDING); },
                PostgresMetadataRepository::upload).stream().findFirst();
    }

    @Override
    public Optional<CleanupIntent> pendingCleanup(UUID id) throws IOException {
        return query("SELECT * FROM riddler_metadata WHERE file_id = ? AND state = ?",
                s -> { s.setObject(1, id); s.setString(2, CLEANUP); },
                PostgresMetadataRepository::cleanup).stream().findFirst();
    }

    @Override
    public List<UploadIntent> pendingUploads() throws IOException {
        return query("SELECT * FROM riddler_metadata WHERE state = ? ORDER BY file_id",
                s -> s.setString(1, PENDING), PostgresMetadataRepository::upload);
    }

    @Override
    public List<CleanupIntent> pendingCleanups() throws IOException {
        return query("SELECT * FROM riddler_metadata WHERE state = ? ORDER BY file_id",
                s -> s.setString(1, CLEANUP), PostgresMetadataRepository::cleanup);
    }

    @Override
    public void close() {
        dataSource.close();
    }
}
