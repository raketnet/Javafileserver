package dk.dc.riddler.server.http;

import dk.dc.riddler.core.cas.TenantId;
import dk.dc.riddler.service.security.*;
import io.javalin.Javalin;
import java.net.URI;
import java.net.http.*;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RequestRateHttpTest {
    @Test void rateRejectionPrecedesAuthentication() throws Exception {
        var tenant=new TenantId(UUID.randomUUID());
        var calls=new AtomicInteger();
        var now=new AtomicLong();
        var security=new RequestSecurity(token->{
            calls.incrementAndGet();
            return new SecurityContext("test",tenant,Set.of(Permission.READ));
        },new AuthorizationPolicy(tenant),(p,o)->{},new RequestRateGate(1,1,now::get));
        var app=Javalin.create(c->{
            c.routes.get("/test",ctx->{security.require(ctx,Permission.READ);ctx.result("ok");});
            new ExceptionMapper().register(c);
        });
        app.start("127.0.0.1",0);
        try(var client=HttpClient.newHttpClient()){
            var request=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+app.port()+"/test"))
                    .header("Authorization","Bearer test").GET().build();
            assertEquals(200,client.send(request,HttpResponse.BodyHandlers.ofString()).statusCode());
            var limited=client.send(request,HttpResponse.BodyHandlers.ofString());
            assertEquals(429,limited.statusCode());
            assertEquals("1",limited.headers().firstValue("Retry-After").orElseThrow());
            assertEquals(1,calls.get());
            now.addAndGet(1_000_000_000);
            assertEquals(200,client.send(request,HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(2,calls.get());
        } finally {app.stop();}
    }
}
