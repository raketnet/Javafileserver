package dk.dc.riddler.server;
import dk.dc.riddler.core.*;
import dk.dc.riddler.service.FileService;
import dk.dc.riddler.service.UploadRequest;
import dk.dc.riddler.spi.StorageConfiguration;
import dk.dc.riddler.spi.StorageRegistry;
import io.javalin.Javalin;
import java.io.*;
import java.util.*;
public final class Application  {
    private Application() {
    }
    private static String env(String key,String fallback) {
        return Optional.ofNullable(System.getenv(key)).filter(s->!s.isBlank()).orElse(fallback);
    }
    public static void main(String[] args)throws Exception  {
        String storageType=env("STORAGE_TYPE","filesystem");
        long maxBytes=Long.parseLong(env("MAX_UPLOAD_BYTES","26214400"));
        if(maxBytes<=0||maxBytes>Long.MAX_VALUE-1048576)throw new IllegalArgumentException("Invalid MAX_UPLOAD_BYTES");
        int port=Integer.parseInt(env("PORT","7070"));
        if(port<1||port>65535)throw new IllegalArgumentException("Invalid PORT");
        var registry = StorageRegistry.discover(Application.class.getClassLoader());
        var values = new HashMap<String, String>();
        values.put("STORAGE_PATH", env("STORAGE_PATH", "./data"));
        values.put("DB_URL", env("DB_URL", "jdbc:postgresql://localhost:5432/riddler"));
        values.put("DB_USER", env("DB_USER", "riddler"));
        values.put("DB_PASSWORD", env("DB_PASSWORD", "riddler"));
        values.put("MAX_UPLOAD_BYTES", Long.toString(maxBytes));
        FileStorage storage = registry.require(storageType.toLowerCase(Locale.ROOT))
                .open(new StorageConfiguration(values));
        var service = new FileService(storage, maxBytes);
        var app=Javalin.create(c->c.http.maxRequestSize=maxBytes+1048576);
        app.get("/health",ctx->ctx.json(Map.of("status","UP")));
        app.get("/health/live",ctx->ctx.json(Map.of("status","UP")));
        app.get("/health/ready",ctx-> {
            service.list(1,0); ctx.json(Map.of("status","READY"));
        });
        app.get("/openapi.yaml",ctx-> {
            ctx.contentType("application/yaml"); try(var in=Application.class.getResourceAsStream("/openapi.yaml")) {
                if(in==null)throw new IOException("Missing OpenAPI"); ctx.result(in.readAllBytes());
            }
        });
        app.get("/swagger",ctx->ctx.html(""" 
  <!doctype html><html><head><title>Riddler API</title><link rel="stylesheet" href="https://unpkg.com/swagger-ui-dist@5/swagger-ui.css"></head><body><div id="swagger-ui"></div><script src="https://unpkg.com/swagger-ui-dist@5/swagger-ui-bundle.js"></script><script>SwaggerUIBundle({url:'/openapi.yaml',dom_id:'#swagger-ui'});</script></body></html>
  """));
        app.post("/api/v1/files",ctx-> {
            var upload=ctx.uploadedFile("file"); if(upload==null) {
                ctx.status(400).json(Map.of("error","Missing multipart file")); return;
            }
            try(var in=upload.content()) {
                var record=service.upload(new UploadRequest(upload.filename(),upload.contentType(),in)); ctx.status(201).header("Location","/api/v1/files/"+record.id()).json(record);
            }
        });
        app.get("/api/v1/files",ctx-> {
            int limit=ctx.queryParamAsClass("limit",Integer.class).getOrDefault(50); int offset=ctx.queryParamAsClass("offset",Integer.class).getOrDefault(0); ctx.json(service.list(limit,offset));
        });
        app.get("/api/v1/files/{id}/metadata",ctx-> {
            var id=UUID.fromString(ctx.pathParam("id")); var info=service.find(id); if(info.isEmpty()) {
                ctx.status(404); return;
            }
            ctx.json(info.get());
        });
        app.get("/api/v1/files/{id}",ctx-> {
            var id=UUID.fromString(ctx.pathParam("id"));
            var download=service.download(id);
            ctx.contentType("application/octet-stream"); ctx.header("Content-Disposition","attachment; filename=\"download\""); ctx.header("X-Content-Type-Options","nosniff"); ctx.result(download.content());
        });
        app.delete("/api/v1/files/{id}",ctx->ctx.status(service.delete(UUID.fromString(ctx.pathParam("id")))?204:404));
        app.exception(UploadTooLargeException.class,(e,ctx)->ctx.status(413).json(Map.of("error","Upload too large")));
        app.exception(StoredFileNotFoundException.class,(e,ctx)->ctx.status(404).json(Map.of("error","File not found")));
        app.exception(io.javalin.http.HttpResponseException.class,(e,ctx)->ctx.status(e.getStatus()).json(Map.of("error",Objects.toString(e.getMessage(),"Invalid request"))));
        app.exception(IllegalArgumentException.class,(e,ctx)->ctx.status(400).json(Map.of("error",e.getMessage())));
        app.exception(Exception.class,(e,ctx)-> {
            System.err.println("Request failed: "+e); ctx.status(500).json(Map.of("error","Internal server error"));
        });
        Runtime.getRuntime().addShutdownHook(new Thread(()-> {
            app.stop(); try {
                storage.close();
            }
            catch(Exception e) {
                System.err.println(e);
            }
        }));
        try  {
            app.start(port);
        }
        catch(RuntimeException e) {
            try {
                storage.close();
            }
            catch(Exception closeError) {
                e.addSuppressed(closeError);
            }
            throw e;
        }
    }
}
