package dk.dc.riddler.server.lifecycle;

import dk.dc.riddler.core.FileStorage;
import dk.dc.riddler.server.config.ServerConfig;
import dk.dc.riddler.server.http.*;
import dk.dc.riddler.service.FileService;
import dk.dc.riddler.spi.StorageRegistry;
import io.javalin.Javalin;
import java.util.concurrent.atomic.AtomicBoolean;

public final class ServerLifecycle implements AutoCloseable {
    private final Javalin app;
    private final FileStorage storage;
    private final AtomicBoolean closed = new AtomicBoolean();

    private ServerLifecycle(Javalin app, FileStorage storage) {
        this.app = app;
        this.storage = storage;
    }

    public static ServerLifecycle start(ServerConfig config, StorageRegistry registry) throws Exception {
        FileStorage storage = registry.require(config.storageType()).open(config.storageConfiguration());
        Javalin app = null;
        try {
            var service = new FileService(storage, config.maxUploadBytes());
            app = Javalin.create(c -> c.http.maxRequestSize = config.maxUploadBytes() + 1048576);
            new FileController(service).register(app);
            new HealthController().register(app, service);
            new OpenApiController().register(app);
            new ExceptionMapper().register(app);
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
    public void close() throws Exception {
        if (!closed.compareAndSet(false, true)) return;
        try {
            app.stop();
        } catch (Exception | Error failure) {
            try { storage.close(); } catch (Exception cleanup) { failure.addSuppressed(cleanup); }
            throw failure;
        }
        storage.close();
    }
}
