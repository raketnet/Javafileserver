package dk.dc.riddler.server.lifecycle;

import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.*;
import dk.dc.riddler.server.config.ServerConfig;
import dk.dc.riddler.spi.StorageRegistry;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.*;
import java.security.interfaces.RSAPublicKey;
import java.time.*;
import java.util.*;
import java.util.concurrent.CountDownLatch;

/** Test-only loopback launcher; never included in the server artifact. */
public final class JwtBenchmarkMain {
    private JwtBenchmarkMain() {}
    public static void main(String[] args) throws Exception {
        if(args.length!=1)throw new IllegalArgumentException("Token directory required");
        var directory=Path.of(args[0]);
        var config=ServerConfig.fromEnvironment(System.getenv());
        if(config.security().development() || !Set.of("cas","cas-s3").contains(config.storageType()))
            throw new IllegalArgumentException("Secured CAS benchmark required");
        var keys=KeyPairGenerator.getInstance("RSA");
        keys.initialize(2048);
        var trusted=keys.generateKeyPair();
        var clock=Clock.systemUTC();
        var tenant=config.storageConfiguration().require("CAS_TENANT_ID");
        var registry=StorageRegistry.discover(JwtBenchmarkMain.class.getClassLoader());
        try(var server=ServerLifecycle.start(config,registry,
                kid->"benchmark".equals(kid)?(RSAPublicKey)trusted.getPublic():null,clock)){
            Runtime.getRuntime().addShutdownHook(new Thread(()->{
                try {server.close();}catch(Exception e){throw new IllegalStateException(e);}
            }));
            writeToken(directory.resolve("valid"),trusted,config,tenant,"files:read files:write files:delete");
            writeToken(directory.resolve("foreign"),trusted,config,UUID.randomUUID().toString(),"files:read files:write files:delete");
            writeToken(directory.resolve("read"),trusted,config,tenant,"files:read");
            Files.createFile(directory.resolve("ready"));
            new CountDownLatch(1).await();
        }
    }

    private static void writeToken(Path path,KeyPair pair,ServerConfig config,String tenant,String scope)throws Exception{
        var now=Instant.now();
        var jwt=new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256)
                .keyID("benchmark").type(new JOSEObjectType("at+jwt")).build(),
                new JWTClaimsSet.Builder().issuer(config.security().issuer())
                        .audience(config.security().audience()).subject("benchmark")
                        .jwtID(UUID.randomUUID().toString()).claim("client_id","benchmark")
                        .claim("tenant_id",tenant).claim("scope",scope)
                        .issueTime(Date.from(now)).expirationTime(Date.from(now.plusSeconds(600))).build());
        jwt.sign(new RSASSASigner(pair.getPrivate()));
        Files.createFile(path,PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        Files.writeString(path,jwt.serialize());
    }
}
