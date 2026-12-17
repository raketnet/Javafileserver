package dk.dc.riddler.server.http;

import dk.dc.riddler.core.HttpTelemetry;
import io.javalin.config.JavalinConfig;

/** Request observations are independent of storage and contain no request identifiers. */
public final class HttpObservations {
    private static final String START = HttpObservations.class.getName() + ".start";

    private HttpObservations() {}

    public static void register(JavalinConfig config, HttpTelemetry telemetry) {
        if (telemetry == HttpTelemetry.NONE) return;
        config.routes.before(ctx -> {
            ctx.attribute(START, System.nanoTime());
            try { telemetry.started(); } catch (RuntimeException ignored) {}
        });
        config.routes.after(ctx -> {
            Long start = ctx.attribute(START);
            if (start == null) return;
            ctx.attribute(START, null);
            try {
                telemetry.completed(operation(ctx.method().name(), ctx.endpoint() == null ? null : ctx.endpoint().path()),
                        HttpTelemetry.Status.fromCode(ctx.statusCode()), System.nanoTime() - start);
            } catch (RuntimeException ignored) {}
        });
    }

    static HttpTelemetry.Operation operation(String method, String path) {
        if (path == null) return HttpTelemetry.Operation.OTHER;
        return switch (method + " " + path) {
            case "POST /api/v1/files" -> HttpTelemetry.Operation.UPLOAD;
            case "GET /api/v1/files" -> HttpTelemetry.Operation.LIST;
            case "GET /api/v1/files/page" -> HttpTelemetry.Operation.PAGE;
            case "GET /api/v1/files/{id}/metadata" -> HttpTelemetry.Operation.METADATA;
            case "GET /api/v1/files/{id}" -> HttpTelemetry.Operation.DOWNLOAD;
            case "DELETE /api/v1/files/{id}" -> HttpTelemetry.Operation.DELETE;
            case "GET /api/v1/files/{id}/processing" -> HttpTelemetry.Operation.PROCESSING;
            case "GET /health/live", "GET /health/ready" -> HttpTelemetry.Operation.HEALTH;
            case "GET /swagger", "GET /openapi.yaml" -> HttpTelemetry.Operation.DOCUMENTATION;
            default -> HttpTelemetry.Operation.OTHER;
        };
    }
}
