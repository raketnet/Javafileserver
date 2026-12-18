package dk.dc.riddler.server.http;

import dk.dc.riddler.service.FileService;
import io.javalin.config.JavalinConfig;
import java.util.UUID;

public final class FileController {
    private final FileService service;

    public FileController(FileService service) {
        this.service = service;
    }

    public void register(JavalinConfig config) {
        config.routes.post("/api/v1/files", ctx -> {
            FileHttpResponses.upload(ctx, service::upload);
        });
        config.routes.get("/api/v1/files", ctx -> {
            int limit = ctx.queryParamAsClass("limit", Integer.class).getOrDefault(50);
            int offset = ctx.queryParamAsClass("offset", Integer.class).getOrDefault(0);
            ctx.json(service.list(limit, offset));
        });
        config.routes.get("/api/v1/files/page", ctx -> {
            FileHttpResponses.page(ctx, service.supportsFilePages(), service::listAfter);
        });
        config.routes.get("/api/v1/files/{id}/metadata", ctx -> {
            var info = service.find(UUID.fromString(ctx.pathParam("id")));
            if (info.isEmpty()) {
                ctx.status(404);
                return;
            }
            ctx.json(info.get());
        });
        config.routes.get("/api/v1/files/{id}", ctx -> {
            FileHttpResponses.download(ctx, service.download(UUID.fromString(ctx.pathParam("id"))));
        });
        config.routes.delete("/api/v1/files/{id}", ctx ->
                ctx.status(service.delete(UUID.fromString(ctx.pathParam("id"))) ? 204 : 404));
    }
}
