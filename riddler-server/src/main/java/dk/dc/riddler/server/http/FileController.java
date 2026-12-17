package dk.dc.riddler.server.http;

import dk.dc.riddler.service.FileService;
import dk.dc.riddler.service.UploadRequest;
import io.javalin.config.JavalinConfig;
import java.util.Map;
import java.util.UUID;

public final class FileController {
    private final FileService service;

    public FileController(FileService service) {
        this.service = service;
    }

    public void register(JavalinConfig config) {
        config.routes.post("/api/v1/files", ctx -> {
            var upload = ctx.uploadedFile("file");
            if (upload == null) {
                ctx.status(400).json(Map.of("error", "Missing multipart file"));
                return;
            }
            try (var in = upload.content()) {
                var record = service.upload(new UploadRequest(upload.filename(), upload.contentType(), in));
                ctx.status(201).header("Location", "/api/v1/files/" + record.id()).json(record);
            }
        });
        config.routes.get("/api/v1/files", ctx -> {
            int limit = ctx.queryParamAsClass("limit", Integer.class).getOrDefault(50);
            int offset = ctx.queryParamAsClass("offset", Integer.class).getOrDefault(0);
            ctx.json(service.list(limit, offset));
        });
        config.routes.get("/api/v1/files/page", ctx -> {
            if(!service.supportsFilePages()) {
                ctx.status(501).json(Map.of("error","Cursor pagination unavailable"));
                return;
            }
            if(ctx.queryParam("offset")!=null) throw new IllegalArgumentException("Offset not supported");
            int limit=ctx.queryParamAsClass("limit",Integer.class).getOrDefault(50);
            String token=ctx.queryParam("cursor");
            var cursor=token==null?null:FileCursorCodec.decode(token);
            ctx.json(FilePageResponse.of(service.listAfter(cursor,limit),limit));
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
            var download = service.download(UUID.fromString(ctx.pathParam("id")));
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
        config.routes.delete("/api/v1/files/{id}", ctx ->
                ctx.status(service.delete(UUID.fromString(ctx.pathParam("id"))) ? 204 : 404));
    }
}
