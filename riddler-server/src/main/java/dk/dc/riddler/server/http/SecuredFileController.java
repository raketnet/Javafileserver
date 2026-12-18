package dk.dc.riddler.server.http;

import dk.dc.riddler.service.security.SecuredFileService;
import dk.dc.riddler.service.security.Permission;
import io.javalin.config.JavalinConfig;
import java.util.UUID;

public final class SecuredFileController {
    private final SecuredFileService service;
    private final RequestSecurity security;

    public SecuredFileController(SecuredFileService service, RequestSecurity security) {
        this.service = java.util.Objects.requireNonNull(service);
        this.security = java.util.Objects.requireNonNull(security);
    }

    public void register(JavalinConfig config) {
        config.routes.post("/api/v1/files", ctx -> {
            var identity=security.require(ctx,Permission.WRITE);
            FileHttpResponses.upload(ctx, request -> service.upload(identity, request));
        });
        config.routes.get("/api/v1/files", ctx -> {
            var identity=security.require(ctx,Permission.READ);
            int limit = ctx.queryParamAsClass("limit", Integer.class).getOrDefault(50);
            int offset = ctx.queryParamAsClass("offset", Integer.class).getOrDefault(0);
            ctx.json(service.list(identity,limit, offset));
        });
        config.routes.get("/api/v1/files/page", ctx -> {
            var identity=security.require(ctx,Permission.READ);
            FileHttpResponses.page(ctx, service.supportsFilePages(), (cursor, limit) -> service.listAfter(identity, cursor, limit));
        });
        config.routes.get("/api/v1/files/{id}/metadata", ctx -> {
            var identity=security.require(ctx,Permission.READ);
            var info = service.find(identity,UUID.fromString(ctx.pathParam("id")));
            if (info.isEmpty()) {
                ctx.status(404);
                return;
            }
            ctx.json(info.get());
        });
        config.routes.get("/api/v1/files/{id}", ctx -> {
            var identity=security.require(ctx,Permission.READ);
            FileHttpResponses.download(ctx, service.download(identity, UUID.fromString(ctx.pathParam("id"))));
        });
        config.routes.delete("/api/v1/files/{id}", ctx -> {
            var identity=security.require(ctx,Permission.DELETE);
            ctx.status(service.delete(identity,UUID.fromString(ctx.pathParam("id"))) ? 204 : 404);
        });
    }
}
