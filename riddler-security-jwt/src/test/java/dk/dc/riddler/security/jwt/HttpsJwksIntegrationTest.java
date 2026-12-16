package dk.dc.riddler.security.jwt;

import com.sun.net.httpserver.HttpsServer;
import com.sun.net.httpserver.HttpsConfigurator;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import javax.net.ssl.*;
import java.io.IOException;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.security.interfaces.RSAPublicKey;
import java.time.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class HttpsJwksIntegrationTest {
    @TempDir Path temp;

    @Test void verifiesRealTlsRotationAndTransportLimits() throws Exception {
        Path store=temp.resolve("server.p12");
        String password="test-only-password";
        String executable=System.getProperty("os.name").startsWith("Windows")?"keytool.exe":"keytool";
        var process=new ProcessBuilder(Path.of(System.getProperty("java.home"),"bin",executable).toString(),
                "-genkeypair","-alias","localhost","-keyalg","RSA","-keysize","2048",
                "-validity","2","-dname","CN=localhost","-ext","SAN=dns:localhost",
                "-storetype","PKCS12","-keystore",store.toString(),
                "-storepass",password,"-keypass",password,"-noprompt")
                .redirectErrorStream(true).redirectOutput(temp.resolve("keytool.log").toFile()).start();
        try {
            assertTrue(process.waitFor(30,TimeUnit.SECONDS),"keytool timeout");
            assertEquals(0,process.exitValue(),Files.readString(temp.resolve("keytool.log")));
        } finally { if(process.isAlive()) process.destroyForcibly(); }
        var ks=KeyStore.getInstance("PKCS12");
        try(var in=Files.newInputStream(store)){ks.load(in,password.toCharArray());}
        var km=KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        km.init(ks,password.toCharArray());
        var serverTls=SSLContext.getInstance("TLS");
        serverTls.init(km.getKeyManagers(),null,null);
        var trustStore=KeyStore.getInstance("PKCS12");
        trustStore.load(null,null);
        trustStore.setCertificateEntry("localhost",ks.getCertificate("localhost"));
        var tm=TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tm.init(trustStore);
        var clientTls=SSLContext.getInstance("TLS");
        clientTls.init(null,tm.getTrustManagers(),null);

        var generator=KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        var first=(RSAPublicKey)generator.generateKeyPair().getPublic();
        var second=(RSAPublicKey)generator.generateKeyPair().getPublic();
        var json=new AtomicReference<>(new JWKSet(new RSAKey.Builder(first).keyID("first").build()).toString());
        var mode=new AtomicReference<>("normal");
        var targetCalls=new AtomicInteger();
        var server=HttpsServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.setHttpsConfigurator(new HttpsConfigurator(serverTls));
        try(var executor=Executors.newVirtualThreadPerTaskExecutor()){
            server.setExecutor(executor);
            server.createContext("/target",exchange->{
                targetCalls.incrementAndGet();
                exchange.sendResponseHeaders(204,-1);
                exchange.close();
            });
            server.createContext("/keys",exchange->{
                try(exchange){
                    switch(mode.get()){
                        case "redirect" -> {
                            exchange.getResponseHeaders().set("Location","/target");
                            exchange.sendResponseHeaders(302,-1);
                        }
                        case "large" -> {
                            exchange.sendResponseHeaders(200,65537);
                            exchange.getResponseBody().write(new byte[65537]);
                        }
                        case "slow" -> {
                            exchange.sendResponseHeaders(200,0);
                            exchange.getResponseBody().write(123);
                            exchange.getResponseBody().flush();
                            try{Thread.sleep(1500);}catch(InterruptedException e){Thread.currentThread().interrupt();}
                            exchange.getResponseBody().write(125);
                        }
                        default -> {
                            byte[] bytes=json.get().getBytes(StandardCharsets.UTF_8);
                            exchange.sendResponseHeaders(200,bytes.length);
                            exchange.getResponseBody().write(bytes);
                        }
                    }
                } catch(IOException ignored){ /* client may cancel limited or timed-out requests */ }
            });
            server.start();
            try {
                String url="https://localhost:"+server.getAddress().getPort()+"/keys";
                var source=new HttpsJwksSource(URI.create(url),Duration.ofSeconds(5),clientTls);
                assertEquals(json.get(),source.fetch());
                assertThrows(IOException.class,()->new HttpsJwksSource(URI.create(url),Duration.ofSeconds(3)).fetch());
                assertThrows(IOException.class,()->new HttpsJwksSource(
                        URI.create(url.replace("localhost","127.0.0.1")),Duration.ofSeconds(3),clientTls).fetch());
                var now=new AtomicReference<>(Instant.now());
                Clock clock=new Clock(){
                    public ZoneId getZone(){return ZoneOffset.UTC;}
                    public Clock withZone(ZoneId zone){return this;}
                    public Instant instant(){return now.get();}
                };
                var cache=new CachedJwksResolver(source,clock,Duration.ofSeconds(10),Duration.ofSeconds(1));
                assertEquals(first,cache.resolve("first"));
                json.set(new JWKSet(new RSAKey.Builder(second).keyID("second").build()).toString());
                now.updateAndGet(t->t.plusSeconds(2));
                assertEquals(second,cache.resolve("second"));
                assertNull(cache.resolve("first"));
                mode.set("redirect");
                assertThrows(IOException.class,source::fetch);
                assertEquals(0,targetCalls.get());
                mode.set("large");
                assertThrows(IOException.class,source::fetch);
                mode.set("slow");
                var shortSource=new HttpsJwksSource(URI.create(url),Duration.ofMillis(500),clientTls);
                assertThrows(IOException.class,shortSource::fetch);
                now.updateAndGet(t->t.plusSeconds(11));
                mode.set("redirect");
                assertThrows(IOException.class,()->cache.resolve("second"));
                assertNull(cache.resolve("second"));
            } finally {server.stop(0);}
        }
    }
}
