package dk.dc.riddler.server.http;

import dk.dc.riddler.service.security.SecuredFileService;
import dk.dc.riddler.service.security.Permission;
import dk.dc.riddler.service.UploadRequest;
import io.javalin.config.JavalinConfig;
import java.util.Map;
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
            var upload = ctx.uploadedFile("file");
            if (upload == null) {
                ctx.status(400).json(Map.of("error", "Missing multipart file"));
                return;
            }
            try (var in = upload.content()) {
                var record = service.upload(identity,new UploadRequest(upload.filename(), upload.contentType(), in));
                ctx.status(201).header("Location", "/api/v1/files/" + record.id()).json(record);
            }
        });
        config.routes.get("/api/v1/files", ctx -> {
            var identity=security.require(ctx,Permission.READ);
            int limit = ctx.queryParamAsClass("limit", Integer.class).getOrDefault(50);
            int offset = ctx.queryParamAsClass("offset", Integer.class).getOrDefault(0);
            ctx.json(service.list(identity,limit, offset));
        });
        config.routes.get("/api/v1/files/page", ctx -> {
            var identity=security.require(ctx,Permission.READ);
            if(!service.supportsFilePages()) {
                ctx.status(501).json(Map.of("error","Cursor pagination unavailable"));
                return;
            }
            if(ctx.queryParam("offset")!=null) throw new IllegalArgumentException("Offset not supported");
            int limit=ctx.queryParamAsClass("limit",Integer.class).getOrDefault(50);
            String token=ctx.queryParam("cursor");
            var cursor=token==null?null:FileCursorCodec.decode(token);
            ctx.json(FilePageResponse.of(service.listAfter(identity,cursor,limit),limit));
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
            var download = service.download(identity,UUID.fromString(ctx.pathParam("id")));
            try {
                ctx.contentType("application/octet-stream");
                ctx.header("Content-Disposition", "attachment; filename=\"download\"");
                ctx.header("X-Content-Type-Options", "nosniff");
                ctx.result(download.content());
            } catch (RuntimeException e) {
                try {
                    download.close();
                } catch (Exception cleanup) {
                    e.addSuppressed(cleanup);
                }
                throw e;
            }
        });
        config.routes.delete("/api/v1/files/{id}", ctx -> {
            var identity=security.require(ctx,Permission.DELETE);
            ctx.status(service.delete(identity,UUID.fromString(ctx.pathParam("id"))) ? 204 : 404);
        });
    }
}
