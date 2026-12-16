package dk.dc.riddler.server;

import dk.dc.riddler.server.http.ExceptionMapper;
import io.javalin.Javalin;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ExceptionDisclosureTest {
    @Test void exceptionDetailsAreNotReturned() throws Exception {
        var app=Javalin.create(c->{
            c.routes.get("/invalid",ctx->{throw new IllegalArgumentException("sensitive-input");});
            c.routes.get("/failure",ctx->{throw new IllegalStateException("sensitive-backend");});
            new ExceptionMapper().register(c);
        });
        app.start("127.0.0.1",0);
        try(var client=HttpClient.newHttpClient()){
            String base="http://127.0.0.1:"+app.port();
            for(String route:new String[]{"invalid","failure"}){
                var response=client.send(HttpRequest.newBuilder(URI.create(base+"/"+route)).GET().build(),
                        HttpResponse.BodyHandlers.ofString());
                assertEquals(route.equals("invalid")?400:500,response.statusCode());
                assertFalse(response.body().contains("sensitive-"));
            }
        } finally {app.stop();}
    }
}
