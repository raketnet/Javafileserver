package dk.dc.riddler.server.http;

import dk.dc.riddler.service.FileService;
import io.javalin.Javalin;
import java.util.Map;

public final class HealthController {
    public void register(Javalin app, FileService service) {
        app.get("/health", ctx -> ctx.json(Map.of("status", "UP")));
        app.get("/health/live", ctx -> ctx.json(Map.of("status", "UP")));
        app.get("/health/ready", ctx -> {
            service.list(1, 0);
            ctx.json(Map.of("status", "READY"));
        });
    }
}
