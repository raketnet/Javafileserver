package dk.dc.riddler.security.jwt;

import com.nimbusds.jose.jwk.*;
import java.security.*;
import java.security.interfaces.RSAPublicKey;
import java.time.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CachedJwksResolverTest {
    @Test void rotatesAndThrottlesUnknownKeysAndRejectsExpiredCache() throws Exception {
        var generator=KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        var first=(RSAPublicKey)generator.generateKeyPair().getPublic();
        var second=(RSAPublicKey)generator.generateKeyPair().getPublic();
        var json=new AtomicReference<>(new JWKSet(new RSAKey.Builder(first).keyID("first").build()).toString());
        var calls=new AtomicInteger();
        var now=new AtomicReference<>(Instant.parse("2026-01-01T00:00:00Z"));
        Clock clock=new Clock() {
            public ZoneId getZone(){return ZoneOffset.UTC;}
            public Clock withZone(ZoneId zone){return this;}
            public Instant instant(){return now.get();}
        };
        var resolver=new CachedJwksResolver(()->{
            calls.incrementAndGet();
            if(json.get()==null) throw new java.io.IOException("offline");
            return json.get();
        },clock,Duration.ofSeconds(30),Duration.ofSeconds(5));
        assertEquals(first,resolver.resolve("first"));
        assertNull(resolver.resolve("unknown"));
        assertEquals(1,calls.get());
        json.set(new JWKSet(new RSAKey.Builder(second).keyID("second").build()).toString());
        now.updateAndGet(t->t.plusSeconds(5));
        assertEquals(second,resolver.resolve("second"));
        assertNull(resolver.resolve("first"));
        assertEquals(2,calls.get());
        json.set(null);
        now.updateAndGet(t->t.plusSeconds(31));
        assertThrows(java.io.IOException.class,()->resolver.resolve("second"));
        assertNull(resolver.resolve("second"));
        assertEquals(3,calls.get());
    }
}
