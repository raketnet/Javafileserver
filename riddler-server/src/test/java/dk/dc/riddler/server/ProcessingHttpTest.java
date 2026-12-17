package dk.dc.riddler.server;

import dk.dc.riddler.core.*;
import dk.dc.riddler.core.cas.TenantId;
import dk.dc.riddler.core.processing.*;
import dk.dc.riddler.service.security.*;
import dk.dc.riddler.server.http.*;
import io.javalin.Javalin;
import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ProcessingHttpTest {
    @Test void authorizesProjectsAndHidesDeletedFiles()throws Exception{
        var tenant=new TenantId(UUID.randomUUID());
        var id=UUID.randomUUID();
        var storage=new TestStorage(tenant,id);
        var policy=new AuthorizationPolicy(tenant);
        TokenAuthenticator auth=token->switch(token){
            case "reader" -> new SecurityContext("reader",tenant,Set.of(Permission.READ));
            case "empty" -> new SecurityContext("empty",tenant,Set.of());
            case "foreign" -> new SecurityContext("foreign",new TenantId(UUID.randomUUID()),Set.of(Permission.READ));
            default -> throw new AuthenticationException();
        };
        var app=Javalin.create(c->{
            new ProcessingController(new ProcessingQueryService(storage,policy),new RequestSecurity(auth,policy)).register(c);
            new ExceptionMapper().register(c);
        });
        app.start(0);
        try(var client=HttpClient.newHttpClient()){
            String base="http://localhost:"+app.port()+"/api/v1/files/";
            for(String token:List.of("","bad","empty","foreign")){
                var response=get(client,base+"invalid/processing",token);
                assertEquals(token.isEmpty()||token.equals("bad")?401:403,response.statusCode());
            }
            assertEquals(0,storage.calls);
            var response=get(client,base+id+"/processing?limit=999","reader");
            assertEquals(200,response.statusCode());
            assertEquals("no-store",response.headers().firstValue("Cache-Control").orElseThrow());
            assertTrue(response.body().contains("NOT_APPLICABLE"));
            assertTrue(response.body().contains("sample text"));
            assertFalse(response.body().contains("claim"));
            assertFalse(response.body().contains(tenant.value().toString()));
            assertEquals(16,storage.limit);
            storage.visible=false;
            assertEquals(404,get(client,base+id+"/processing","reader").statusCode());
        }finally{app.stop();}
    }

    private static HttpResponse<String> get(HttpClient client,String url,String token)throws Exception{
        var request=HttpRequest.newBuilder(URI.create(url)).GET();
        if(!token.isEmpty())request.header("Authorization","Bearer "+token);
        return client.send(request.build(),HttpResponse.BodyHandlers.ofString());
    }

    private static final class TestStorage implements FileStorage,ProcessingReadPort {
        final TenantId tenant;
        final UUID id;
        volatile boolean visible=true;
        volatile int calls,limit;
        TestStorage(TenantId tenant,UUID id){this.tenant=tenant;this.id=id;}
        public Optional<FileRecord> find(UUID requested){
            calls++;
            return visible&&id.equals(requested)?Optional.of(new FileRecord(id,"sample.txt","text/plain",1,"",Instant.now())):Optional.empty();
        }
        public List<ProcessingJob> listProcessing(TenantId requested,UUID file,int limit,int offset){
            assertEquals(tenant,requested);
            assertEquals(id,file);
            this.limit=limit;
            var now=Instant.now();
            return List.of(new ProcessingJob(new ProcessingJobId(tenant,id,"tika","v1"),
                    ProcessingStatus.COMPLETED,1,now,now,null,null));
        }
        public Optional<ProcessingResult> processingResult(ProcessingJobId job){
            return Optional.of(new ProcessingResult(job,"test",Instant.now(),
                    ProcessingResult.Verdict.NOT_APPLICABLE,Map.of("text","sample text")));
        }
        public FileRecord save(String n,String t,InputStream in){throw new UnsupportedOperationException();}
        public List<FileRecord> list(int l,int o){throw new UnsupportedOperationException();}
        public InputStream open(UUID id){throw new UnsupportedOperationException();}
        public boolean delete(UUID id){visible=false;return true;}
    }
}
