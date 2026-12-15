package dk.dc.riddler.composed;

import dk.dc.riddler.core.FileStorage;
import dk.dc.riddler.core.UploadPolicy;
import dk.dc.riddler.filesystem.FilesystemBlobStore;
import dk.dc.riddler.filesystem.FilesystemStorageNamespace;
import dk.dc.riddler.filesystem.FilesystemStorageOwnership;
import dk.dc.riddler.postgres.PostgresMetadataRepository;
import dk.dc.riddler.postgres.PostgresStorageNamespace;
import dk.dc.riddler.service.StorageCoordinator;
import dk.dc.riddler.spi.StorageConfiguration;
import dk.dc.riddler.spi.StorageProvider;

import java.io.IOException;
import java.nio.file.Path;
import java.util.UUID;

/** Composition adapter for a provisioned, single-host PostgreSQL/local filesystem pair. */
public final class ComposedStorageProvider implements StorageProvider {
    @Override public String id() { return "composed"; }

    private record Settings(Path root, String url, String user, String password, long maxBytes) {
        static Settings read(StorageConfiguration config) {
            if (!"true".equals(config.getOrDefault("COMPOSED_SINGLE_HOST", "false"))) {
                throw new IllegalArgumentException("Composed storage requires explicit single-host acknowledgement");
            }
            long limit = Long.parseLong(config.getOrDefault("MAX_UPLOAD_BYTES",
                    Long.toString(UploadPolicy.DEFAULT_MAX_BYTES)));
            new UploadPolicy(limit);
            return new Settings(Path.of(config.require("STORAGE_PATH")), config.require("DB_URL"),
                    config.require("DB_USER"), config.require("DB_PASSWORD"), limit);
        }

        PostgresMetadataRepository repository() {
            return new PostgresMetadataRepository(url, user, password);
        }

        PostgresStorageNamespace namespace() {
            return new PostgresStorageNamespace(url, user, password);
        }

        @Override public String toString() { return "Settings[redacted]"; }
    }

    @Override
    public FileStorage open(StorageConfiguration configuration) throws IOException {
        var settings = Settings.read(configuration);
        var owner = FilesystemStorageOwnership.acquire(settings.root());
        PostgresMetadataRepository metadata = null;
        FilesystemBlobStore blobs = null;
        try {
            UUID namespace = FilesystemStorageNamespace.read(settings.root());
            metadata = settings.repository();
            settings.namespace().verify(namespace);
            blobs = new FilesystemBlobStore(settings.root(), settings.maxBytes());
            blobs.recoverStaging();
            return StorageCoordinator.recoverAndOpen(metadata, blobs, settings.maxBytes(), owner);
        } catch (IOException | RuntimeException | Error failure) {
            closeAfterFailure(blobs, failure);
            closeAfterFailure(metadata, failure);
            closeAfterFailure(owner, failure);
            throw failure;
        }
    }

    /** Explicit offline provisioning; never invoked by open or normal server startup. */
    public static void initialize(StorageConfiguration configuration) throws IOException {
        var settings = Settings.read(configuration);
        try (var owner = FilesystemStorageOwnership.acquire(settings.root());
             var metadata = settings.repository()) {
            owner.ensureHeld();
            UUID namespace = UUID.randomUUID();
            FilesystemStorageNamespace.initialize(settings.root(), namespace);
            settings.namespace().initialize(namespace);
        }
    }

    private static void closeAfterFailure(AutoCloseable resource, Throwable failure) {
        if (resource == null) return;
        try { resource.close(); } catch (Exception cleanup) { failure.addSuppressed(cleanup); }
    }

    /** Offline provisioning entry point; run via java -cp server.jar ... */
    public static void main(String[] args) throws IOException {
        if (args.length != 1 || !"initialize".equals(args[0])) {
            throw new IllegalArgumentException("Expected explicit initialize command");
        }
        initialize(new StorageConfiguration(System.getenv()));
    }
}
