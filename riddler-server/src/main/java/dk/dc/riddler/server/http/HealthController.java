package dk.dc.riddler.server.http;

import dk.dc.riddler.service.FileService;
import io.javalin.config.JavalinConfig;
import java.util.Map;

public final class HealthController {
    public void register(JavalinConfig config, FileService service) {
        config.routes.get("/health", ctx -> ctx.json(Map.of("status", "UP")));
        config.routes.get("/health/live", ctx -> ctx.json(Map.of("status", "UP")));
        config.routes.get("/health/ready", ctx -> {
            service.list(1, 0);
            ctx.json(Map.of("status", "READY"));
        });
    }
}
