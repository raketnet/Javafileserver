package dk.dc.riddler.server;

import dk.dc.riddler.core.FileStorage;
import dk.dc.riddler.core.cas.TenantId;
import dk.dc.riddler.service.FileService;
import dk.dc.riddler.service.security.*;
import dk.dc.riddler.server.http.*;
import io.javalin.Javalin;
import java.lang.reflect.Proxy;
import java.net.URI;
import java.net.http.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SecuredHttpIntegrationTest {
    @Test void rejectsEveryRouteBeforeStorageOrParsing() throws Exception {
        var tenant=new TenantId(UUID.randomUUID());
        var policy=new AuthorizationPolicy(tenant);
        var calls=new AtomicInteger();
        var storage=(FileStorage)Proxy.newProxyInstance(FileStorage.class.getClassLoader(),
                new Class<?>[]{FileStorage.class},(p,m,a)-> {
                    calls.incrementAndGet();
                    if(m.getName().equals("list")) return List.of();
                    throw new AssertionError(m.getName());
                });
        TokenAuthenticator authenticator=token->switch(token){
            case "reader" -> new SecurityContext("reader",tenant,Set.of(Permission.READ));
            case "empty" -> new SecurityContext("empty",tenant,Set.of());
            case "foreign" -> new SecurityContext("foreign",new TenantId(UUID.randomUUID()),EnumSet.allOf(Permission.class));
            default -> throw new AuthenticationException();
        };
        var service=new SecuredFileService(new FileService(storage,16),policy);
        var audit=new java.util.concurrent.ConcurrentLinkedQueue<SecurityAudit.Outcome>();
        var app=Javalin.create(c->{
            new SecuredFileController(service,new RequestSecurity(authenticator,policy,(permission,outcome)->audit.add(outcome))).register(c);
            new ExceptionMapper().register(c);
        });
        app.start(0);
        try(var client=HttpClient.newHttpClient()){
            String base="http://localhost:"+app.port()+"/api/v1/files";
            for(String[] route:new String[][]{{"GET",""},{"GET","/page?cursor=invalid"},{"GET","/invalid"},{"GET","/invalid/metadata"},{"POST",""},{"DELETE","/invalid"}}){
                for(String token:new String[]{"","bad","empty","foreign"}){
                    var request=HttpRequest.newBuilder(URI.create(base+route[1]))
                            .method(route[0],HttpRequest.BodyPublishers.noBody());
                    if(!token.isEmpty()) request.header("Authorization","Bearer "+token);
                    var response=client.send(request.build(),HttpResponse.BodyHandlers.ofString());
                    int expected=token.isEmpty()||token.equals("bad")?401:403;
                    assertEquals(expected,response.statusCode(),route[0]+" "+route[1]);
                    if(expected==401) assertEquals("Bearer",response.headers().firstValue("WWW-Authenticate").orElseThrow());
                }
            }
            assertEquals(0,calls.get());
            assertEquals(403,client.send(HttpRequest.newBuilder(URI.create(base))
                    .header("Authorization","Bearer reader").POST(HttpRequest.BodyPublishers.noBody()).build(),
                    HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(0,calls.get());
            assertEquals(200,client.send(HttpRequest.newBuilder(URI.create(base))
                    .header("Authorization","Bearer reader").GET().build(),HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(1,calls.get());
            assertEquals(12,java.util.Collections.frequency(audit,SecurityAudit.Outcome.INVALID_CREDENTIALS));
            assertEquals(13,java.util.Collections.frequency(audit,SecurityAudit.Outcome.DENIED));
            assertEquals(1,java.util.Collections.frequency(audit,SecurityAudit.Outcome.GRANTED));
        } finally {app.stop();}
    }
}
