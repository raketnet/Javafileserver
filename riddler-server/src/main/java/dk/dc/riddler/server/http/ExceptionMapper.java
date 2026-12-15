package dk.dc.riddler.server.http;

import dk.dc.riddler.core.StoredFileNotFoundException;
import dk.dc.riddler.core.UploadTooLargeException;
import dk.dc.riddler.core.UploadCapacityException;
import io.javalin.Javalin;
import io.javalin.http.HttpResponseException;
import org.slf4j.LoggerFactory;
import java.util.Map;
import java.util.Objects;

public final class ExceptionMapper {
    public void register(Javalin app) {
        app.exception(UploadCapacityException.class,
                (e, ctx) -> ctx.status(503).header("Retry-After", "1").json(Map.of("error", "Upload capacity exhausted")));
        app.exception(UploadTooLargeException.class,
                (e, ctx) -> ctx.status(413).json(Map.of("error", "Upload too large")));
        app.exception(StoredFileNotFoundException.class,
                (e, ctx) -> ctx.status(404).json(Map.of("error", "File not found")));
        app.exception(HttpResponseException.class,
                (e, ctx) -> ctx.status(e.getStatus()).json(Map.of("error",
                        Objects.toString(e.getMessage(), "Invalid request"))));
        app.exception(IllegalArgumentException.class,
                (e, ctx) -> ctx.status(400).json(Map.of("error",
                        Objects.toString(e.getMessage(), "Invalid request"))));
        app.exception(Exception.class, (e, ctx) -> {
            LoggerFactory.getLogger(ExceptionMapper.class).error("Request failed", e);
            ctx.status(500).json(Map.of("error", "Internal server error"));
        });
    }
}
