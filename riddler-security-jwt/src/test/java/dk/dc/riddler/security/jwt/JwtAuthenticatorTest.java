package dk.dc.riddler.security.jwt;

import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.*;
import dk.dc.riddler.service.security.*;
import org.junit.jupiter.api.*;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPublicKey;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class JwtAuthenticatorTest {
    private static final Instant NOW=Instant.parse("2026-01-01T12:00:00Z");
    private static final UUID TENANT=UUID.randomUUID();
    private static KeyPair trusted,foreign;
    private JwtAuthenticator verifier;

    @BeforeAll static void keys() throws Exception {
        var generator=KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        trusted=generator.generateKeyPair();
        foreign=generator.generateKeyPair();
    }
    @BeforeEach void setup() {
        verifier=new JwtAuthenticator("https://issuer.example","riddler","key-1",
                (RSAPublicKey)trusted.getPublic(),Clock.fixed(NOW,ZoneOffset.UTC),Duration.ZERO,Duration.ofMinutes(15));
    }
    private JWTClaimsSet.Builder claims() {
        return new JWTClaimsSet.Builder().issuer("https://issuer.example").audience("riddler")
                .subject("subject").jwtID("id").claim("client_id","client")
                .claim("tenant_id",TENANT.toString()).claim("scope","files:read files:unknown *")
                .issueTime(Date.from(NOW.minusSeconds(30))).expirationTime(Date.from(NOW.plusSeconds(60)));
    }
    private String token(JWTClaimsSet claims,KeyPair pair,String type,String kid,JWSAlgorithm algorithm) throws Exception {
        var jwt=new SignedJWT(new JWSHeader.Builder(algorithm).type(new JOSEObjectType(type)).keyID(kid).build(),claims);
        jwt.sign(new RSASSASigner(pair.getPrivate()));
        return jwt.serialize();
    }
    private String token(JWTClaimsSet.Builder claims) throws Exception {
        return token(claims.build(),trusted,"at+jwt","key-1",JWSAlgorithm.RS256);
    }
    @Test void verifiesIdentityAndExactScopes() throws Exception {
        var identity=verifier.authenticate(token(claims()));
        assertEquals(TENANT,identity.tenant().value());
        assertEquals(Set.of(Permission.READ),identity.permissions());
    }
    @Test void rejectsInvalidSignatureTypeKeyAndAlgorithm() throws Exception {
        var c=claims().build();
        for(String invalid:List.of(token(c,foreign,"at+jwt","key-1",JWSAlgorithm.RS256),
                token(c,trusted,"JWT","key-1",JWSAlgorithm.RS256),
                token(c,trusted,"at+jwt","unknown",JWSAlgorithm.RS256),
                token(c,trusted,"at+jwt","key-1",JWSAlgorithm.RS512),"not.jwt","a".repeat(16385))) {
            assertThrows(AuthenticationException.class,()->verifier.authenticate(invalid));
        }
    }
    @Test void rejectsMissingClaimsAndUntrustedKeyHeaders() throws Exception {
        for(var c:List.of(claims().expirationTime(null),claims().issueTime(null),
                claims().jwtID(null),claims().claim("tenant_id",null))) {
            String invalid=token(c);
            assertThrows(AuthenticationException.class,()->verifier.authenticate(invalid));
        }
        var jwt=new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256)
                .type(new JOSEObjectType("at+jwt")).keyID("key-1")
                .jwkURL(java.net.URI.create("https://untrusted.example/keys")).build(),claims().build());
        jwt.sign(new RSASSASigner(trusted.getPrivate()));
        assertThrows(AuthenticationException.class,()->verifier.authenticate(jwt.serialize()));
    }

    @Test void rejectsInvalidClaims() throws Exception {
        for(var c:List.of(claims().issuer("https://other.example"),claims().audience("other"),
                claims().expirationTime(Date.from(NOW)),claims().issueTime(Date.from(NOW.plusSeconds(1))),
                claims().notBeforeTime(Date.from(NOW.plusSeconds(1))),claims().expirationTime(Date.from(NOW.plusSeconds(3600))),
                claims().claim("tenant_id","bad"),claims().subject(""),claims().claim("client_id",""),
                claims().claim("scope",List.of("files:read")))) {
            String invalid=token(c);
            assertThrows(AuthenticationException.class,()->verifier.authenticate(invalid));
        }
    }
}
