package dk.dc.riddler.server.http;

import dk.dc.riddler.core.FileRecord;
import dk.dc.riddler.core.cas.FileCursor;
import dk.dc.riddler.service.DownloadHandle;
import dk.dc.riddler.service.UploadRequest;
import io.javalin.http.Context;
import java.io.IOException;
import java.util.List;
import java.util.Map;

/** Shared HTTP representation logic. Controllers authorize before invoking these helpers. */
final class FileHttpResponses {
    private FileHttpResponses() {}

    @FunctionalInterface
    interface Upload {
        FileRecord execute(UploadRequest request) throws IOException;
    }

    @FunctionalInterface
    interface Page {
        List<FileRecord> execute(FileCursor cursor, int limit) throws IOException;
    }

    static void upload(Context ctx, Upload action) throws IOException {
        var upload = ctx.uploadedFile("file");
        if (upload == null) {
            ctx.status(400).json(Map.of("error", "Missing multipart file"));
            return;
        }
        try (var in = upload.content()) {
            var record = action.execute(new UploadRequest(upload.filename(), upload.contentType(), in));
            ctx.status(201).header("Location", "/api/v1/files/" + record.id()).json(record);
        }
    }

    static void page(Context ctx, boolean supported, Page action) throws IOException {
        if (!supported) {
            ctx.status(501).json(Map.of("error", "Cursor pagination unavailable"));
            return;
        }
        if (ctx.queryParam("offset") != null) throw new IllegalArgumentException("Offset not supported");
        int limit = ctx.queryParamAsClass("limit", Integer.class).getOrDefault(50);
        String token = ctx.queryParam("cursor");
        var cursor = token == null ? null : FileCursorCodec.decode(token);
        ctx.json(FilePageResponse.of(action.execute(cursor, limit), limit));
    }

    static void download(Context ctx, DownloadHandle download) {
        try {
            ctx.contentType("application/octet-stream");
            ctx.header("Content-Disposition", "attachment; filename=\"download\"");
            ctx.header("X-Content-Type-Options", "nosniff");
            ctx.result(download.content());
        } catch (RuntimeException failure) {
            try {
                download.close();
            } catch (Exception cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }
}
