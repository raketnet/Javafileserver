package dk.dc.riddler.server.http;

import io.javalin.config.JavalinConfig;
import java.io.IOException;

public final class OpenApiController {
    public void register(JavalinConfig config) {
        config.routes.get("/openapi.yaml", ctx -> {
            ctx.contentType("application/yaml");
            try (var in = getClass().getResourceAsStream("/openapi.yaml")) {
                if (in == null) throw new IOException("Missing OpenAPI");
                ctx.result(in.readAllBytes());
            }
        });
        config.routes.get("/swagger", ctx -> ctx.html("""
                <!doctype html><html><head><title>Riddler API</title><link rel="stylesheet" href="https://unpkg.com/swagger-ui-dist@5/swagger-ui.css"></head><body><div id="swagger-ui"></div><script src="https://unpkg.com/swagger-ui-dist@5/swagger-ui-bundle.js"></script><script>SwaggerUIBundle({url:'/openapi.yaml',dom_id:'#swagger-ui'});</script></body></html>
                """));
    }
}
