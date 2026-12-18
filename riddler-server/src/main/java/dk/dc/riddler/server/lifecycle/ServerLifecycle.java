package dk.dc.riddler.server.lifecycle;

import dk.dc.riddler.core.FileStorage;
import dk.dc.riddler.server.config.ServerConfig;
import dk.dc.riddler.server.http.*;
import dk.dc.riddler.service.FileService;
import dk.dc.riddler.spi.StorageRegistry;
import io.javalin.Javalin;
import dk.dc.riddler.service.security.*;
import dk.dc.riddler.security.jwt.*;
import dk.dc.riddler.core.cas.TenantId;
import java.time.*;
import java.util.UUID;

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
        var settings=config.security();
        var clock=Clock.systemUTC();
        RsaKeyResolver keys=settings.development()?null:new CachedJwksResolver(
                new HttpsJwksSource(settings.jwks(),Duration.ofSeconds(3)),
                clock,Duration.ofMinutes(5),Duration.ofSeconds(10));
        return start(config,registry,keys,clock);
    }

    /** Package-local composition seam for deterministic signed-token integration tests. */
    static ServerLifecycle start(ServerConfig config, StorageRegistry registry,
                                 RsaKeyResolver keys, Clock clock) throws Exception {
        var settings=config.security();
        var policy=settings.development()?null:new AuthorizationPolicy(new TenantId(
                UUID.fromString(config.storageConfiguration().require("CAS_TENANT_ID"))));
        var authenticator=settings.development()?null:new JwtAuthenticator(settings.issuer(),settings.audience(),
                java.util.Objects.requireNonNull(keys),
                clock,Duration.ofSeconds(30),Duration.ofMinutes(15));
        FileStorage storage = registry.require(config.storageType()).open(config.storageConfiguration());
        Javalin app = null;
        try {
            var service = new FileService(storage, config.maxUploadBytes());
            var telemetry = storage instanceof dk.dc.riddler.core.HttpTelemetrySource source
                    ? source.httpTelemetry() : dk.dc.riddler.core.HttpTelemetry.NONE;
            app = Javalin.create(c -> {
                HttpObservations.register(c, telemetry);
                c.http.maxRequestSize = config.maxUploadBytes() + 1048576;
                if(settings.development()) {
                    new FileController(service).register(c);
                    new HealthController().register(c, service);
                    new OpenApiController().register(c);
                } else {
                    var requestSecurity=new RequestSecurity(authenticator,policy);
                    new SecuredFileController(new SecuredFileService(service,policy),requestSecurity).register(c);
                    if(storage instanceof dk.dc.riddler.core.processing.ProcessingReadPort)
                        new ProcessingController(new ProcessingQueryService(storage,policy),requestSecurity).register(c);
                    c.routes.get("/health/live",ctx->ctx.json(java.util.Map.of("status","UP")));
                }
                new ExceptionMapper().register(c);
            });
            app.start("127.0.0.1", config.port());
            return new ServerLifecycle(app, storage);
        } catch (Exception | Error failure) {
            cleanupFailedStartup(app == null ? null : app::stop, storage, failure);
            throw failure;
        }
    }

    /** Preserve storage ownership if HTTP termination cannot be established. */
    static void cleanupFailedStartup(Runnable stopHttp, FileStorage storage, Throwable failure) {
        if (stopHttp != null) {
            try {
                stopHttp.run();
            } catch (RuntimeException | Error cleanup) {
                if (cleanup != failure) failure.addSuppressed(cleanup);
                return;
            }
        }
        try {
            storage.close();
        } catch (Exception | Error cleanup) {
            if (cleanup != failure) failure.addSuppressed(cleanup);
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
