package dk.dc.riddler.server.lifecycle;

import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.*;
import dk.dc.riddler.server.config.*;
import dk.dc.riddler.spi.*;
import dk.dc.riddler.composed.CasStorageProvider;
import java.net.URI;
import java.net.http.*;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPublicKey;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.testcontainers.containers.PostgreSQLContainer;
import static org.junit.jupiter.api.Assertions.*;

class SignedCasHttpTest {
    @TempDir Path root;
    private static final Instant NOW=Instant.parse("2026-01-01T12:00:00Z");
    private static final String ISSUER="https://issuer.example";

    @Test void signedTokensProtectActualCasNamespace() throws Exception {
        var generator=KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        var trusted=generator.generateKeyPair();
        var foreign=generator.generateKeyPair();
        var tenant=UUID.randomUUID();
        try(var db=new PostgreSQLContainer<>("postgres:17")){
            db.start();
            var storage=new StorageConfiguration(Map.of(
                    "STORAGE_PATH",root.toString(),"MAX_UPLOAD_BYTES","16",
                    "DB_URL",db.getJdbcUrl(),"DB_USER",db.getUsername(),"DB_PASSWORD",db.getPassword(),
                    "CAS_SINGLE_HOST","true","CAS_TENANT_ID",tenant.toString()));
            CasStorageProvider.initialize(storage);
            var config=new ServerConfig(0,16,"cas",storage,
                    new SecuritySettings(false,ISSUER,"riddler",URI.create(ISSUER+"/keys")));
            var registry=StorageRegistry.discover(getClass().getClassLoader());
            String all=token(trusted,tenant,"files:read files:write files:delete");
            String read=token(trusted,tenant,"files:read");
            String wrongTenant=token(trusted,UUID.randomUUID(),"files:read files:write files:delete");
            String badSignature=token(foreign,tenant,"files:read files:write files:delete");
            try(var server=ServerLifecycle.start(config,registry,
                    kid->"key".equals(kid)?(RSAPublicKey)trusted.getPublic():null,
                    Clock.fixed(NOW,ZoneOffset.UTC));var client=HttpClient.newHttpClient()){
                String base="http://127.0.0.1:"+server.port();
                String files=base+"/api/v1/files";
                assertEquals(200,call(client,"GET",base+"/health/live",null,false).statusCode());
                for(String path:List.of("/health/ready","/swagger","/openapi.yaml"))
                    assertEquals(404,call(client,"GET",base+path,null,false).statusCode());
                assertEquals(401,call(client,"GET",files,null,false).statusCode());
                assertEquals(401,call(client,"POST",files,badSignature,false).statusCode());
                assertEquals(403,call(client,"POST",files,wrongTenant,false).statusCode());
                assertEquals(403,call(client,"POST",files,read,false).statusCode());
                assertEquals("[]",call(client,"GET",files,read,false).body());
                var upload=call(client,"POST",files,all,true);
                assertEquals(201,upload.statusCode(),upload.body());
                String file=base+upload.headers().firstValue("Location").orElseThrow();
                for(String path:List.of(files,file,file+"/metadata")){
                    assertEquals(403,call(client,"GET",path,wrongTenant,false).statusCode());
                    assertEquals(401,call(client,"GET",path,badSignature,false).statusCode());
                    assertEquals(200,call(client,"GET",path,read,false).statusCode());
                }
                assertEquals("abc",call(client,"GET",file,read,false).body());
                assertEquals(403,call(client,"DELETE",file,read,false).statusCode());
                assertEquals(403,call(client,"DELETE",file,wrongTenant,false).statusCode());
                assertEquals(200,call(client,"GET",file,read,false).statusCode());
                assertEquals(204,call(client,"DELETE",file,all,false).statusCode());
                assertEquals(404,call(client,"GET",file,read,false).statusCode());
            }
        }
    }

    private String token(KeyPair pair,UUID tenant,String scope) throws Exception {
        var jwt=new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256)
                .keyID("key").type(new JOSEObjectType("at+jwt")).build(),
                new JWTClaimsSet.Builder().issuer(ISSUER).audience("riddler").subject("subject")
                        .jwtID(UUID.randomUUID().toString()).claim("client_id","client")
                        .claim("tenant_id",tenant.toString()).claim("scope",scope)
                        .issueTime(Date.from(NOW.minusSeconds(1))).expirationTime(Date.from(NOW.plusSeconds(60))).build());
        jwt.sign(new RSASSASigner(pair.getPrivate()));
        return jwt.serialize();
    }

    private HttpResponse<String> call(HttpClient client,String method,String url,String token,boolean multipart) throws Exception {
        var request=HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(10));
        if(token!=null) request.header("Authorization","Bearer "+token);
        if(multipart){
            request.header("Content-Type","multipart/form-data; boundary=riddler");
            request.method(method,HttpRequest.BodyPublishers.ofString("--riddler\r\nContent-Disposition: form-data; name=\"file\"; filename=\"test.txt\"\r\nContent-Type: text/plain\r\n\r\nabc\r\n--riddler--\r\n"));
        }else request.method(method,HttpRequest.BodyPublishers.noBody());
        return client.send(request.build(),HttpResponse.BodyHandlers.ofString());
    }
}
