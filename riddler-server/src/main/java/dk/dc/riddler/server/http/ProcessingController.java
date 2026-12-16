package dk.dc.riddler.server.http;

import dk.dc.riddler.service.security.Permission;
import dk.dc.riddler.service.security.ProcessingQueryService;
import io.javalin.config.JavalinConfig;
import java.util.UUID;

public final class ProcessingController {
    private final ProcessingQueryService service;
    private final RequestSecurity security;

    public ProcessingController(ProcessingQueryService service,RequestSecurity security){
        this.service=java.util.Objects.requireNonNull(service);
        this.security=java.util.Objects.requireNonNull(security);
    }

    public void register(JavalinConfig config){
        config.routes.get("/api/v1/files/{id}/processing",ctx->{
            var identity=security.require(ctx,Permission.READ);
            var id=UUID.fromString(ctx.pathParam("id"));
            int limit=ctx.queryParamAsClass("limit",Integer.class).getOrDefault(16);
            int offset=ctx.queryParamAsClass("offset",Integer.class).getOrDefault(0);
            ctx.header("Cache-Control","no-store");
            var result=service.list(identity,id,limit,offset);
            if(result.isEmpty()){ctx.status(404);return;}
            ctx.json(result.get());
        });
    }
}
