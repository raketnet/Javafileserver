package dk.dc.riddler.server.lifecycle;

import dk.dc.riddler.core.FileStorage;
import dk.dc.riddler.server.config.ServerConfig;
import dk.dc.riddler.server.http.*;
import dk.dc.riddler.service.FileService;
import dk.dc.riddler.spi.StorageRegistry;
import io.javalin.Javalin;

public final class ServerLifecycle implements AutoCloseable {
    private final Javalin app;
    private final FileStorage storage;
    private boolean stopped;
    private boolean closed;

    private ServerLifecycle(Javalin app, FileStorage storage) {
        this.app = app;
        this.storage = storage;
    }

    public static ServerLifecycle start(ServerConfig config, StorageRegistry registry) throws Exception {
        FileStorage storage = registry.require(config.storageType()).open(config.storageConfiguration());
        Javalin app = null;
        try {
            var service = new FileService(storage, config.maxUploadBytes());
            app = Javalin.create(c -> {
                c.http.maxRequestSize = config.maxUploadBytes() + 1048576;
                new FileController(service).register(c);
                new HealthController().register(c, service);
                new OpenApiController().register(c);
                new ExceptionMapper().register(c);
            });
            app.start(config.port());
            return new ServerLifecycle(app, storage);
        } catch (Exception | Error failure) {
            if (app != null) {
                try { app.stop(); } catch (Exception cleanup) { failure.addSuppressed(cleanup); }
            }
            try { storage.close(); } catch (Exception cleanup) { failure.addSuppressed(cleanup); }
            throw failure;
        }
    }

    public int port() {
        return app.port();
    }

    @Override
    public synchronized void close() throws Exception {
        if (closed) return;
        // Never release storage while HTTP shutdown has failed.
        if (!stopped) {
            app.stop();
            stopped = true;
        }
        // A failed reader drain is retryable without restarting the HTTP server.
        storage.close();
        closed = true;
    }
}
