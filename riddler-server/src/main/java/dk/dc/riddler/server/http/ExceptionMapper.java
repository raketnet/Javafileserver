package dk.dc.riddler.server.http;

import dk.dc.riddler.core.StoredFileNotFoundException;
import dk.dc.riddler.core.UploadTooLargeException;
import dk.dc.riddler.core.UploadCapacityException;
import io.javalin.config.JavalinConfig;
import io.javalin.http.HttpResponseException;
import org.slf4j.LoggerFactory;
import java.util.Map;

public final class ExceptionMapper {
    private static final org.slf4j.Logger LOG = LoggerFactory.getLogger(ExceptionMapper.class);
    private final FailureLogLimiter failureLogs = new FailureLogLimiter(System::nanoTime,
            () -> LOG.error("Request failed (details suppressed)"),
            count -> LOG.warn("Repeated request failures suppressed={}", count));

    public void register(JavalinConfig config) {
        config.routes.exception(RequestRateException.class,
                (e, ctx) -> ctx.status(429).header("Retry-After", "1").json(Map.of("error", "Request rate exceeded")));
        config.routes.exception(AuthenticationCapacityException.class,
                (e, ctx) -> ctx.status(503).header("Retry-After", "1").json(Map.of("error", "Authentication capacity exhausted")));
        config.routes.exception(dk.dc.riddler.service.security.AuthenticationException.class,
                (e, ctx) -> ctx.status(401).header("WWW-Authenticate", "Bearer").json(Map.of("error", "Invalid credentials")));
        config.routes.exception(dk.dc.riddler.service.security.AccessDeniedException.class,
                (e, ctx) -> ctx.status(403).json(Map.of("error", "Access denied")));
        config.routes.exception(UploadCapacityException.class,
                (e, ctx) -> ctx.status(503).header("Retry-After", "1").json(Map.of("error", "Upload capacity exhausted")));
        config.routes.exception(UploadTooLargeException.class,
                (e, ctx) -> ctx.status(413).json(Map.of("error", "Upload too large")));
        config.routes.exception(StoredFileNotFoundException.class,
                (e, ctx) -> ctx.status(404).json(Map.of("error", "File not found")));
        config.routes.exception(HttpResponseException.class,
                (e, ctx) -> ctx.status(e.getStatus()).json(Map.of("error",
                        "Invalid request")));
        config.routes.exception(IllegalArgumentException.class,
                (e, ctx) -> ctx.status(400).json(Map.of("error",
                        "Invalid request")));
        config.routes.exception(Exception.class, (e, ctx) -> {
            failureLogs.record();
            ctx.status(500).json(Map.of("error", "Internal server error"));
        });
    }
}
