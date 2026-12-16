package dk.dc.riddler.security.jwt;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jwt.SignedJWT;
import dk.dc.riddler.core.cas.TenantId;
import dk.dc.riddler.service.security.*;
import java.security.interfaces.RSAPublicKey;
import java.time.*;
import java.util.*;

/** Strict access-token profile with trusted RSA key resolution. */
public final class JwtAuthenticator implements TokenAuthenticator {
    private final String issuer,audience;
    private final RsaKeyResolver keys;
    private final Clock clock;
    private final Duration skew,maxLifetime;

    public JwtAuthenticator(String issuer,String audience,String keyId,RSAPublicKey key,
                            Clock clock,Duration skew,Duration maxLifetime) {
        this(issuer,audience,staticKey(keyId,key),clock,skew,maxLifetime);
    }

    public JwtAuthenticator(String issuer,String audience,RsaKeyResolver keys,
                            Clock clock,Duration skew,Duration maxLifetime) {
        this.issuer=required(issuer);
        this.audience=required(audience);
        this.keys=Objects.requireNonNull(keys);
        this.clock=Objects.requireNonNull(clock);
        this.skew=Objects.requireNonNull(skew);
        this.maxLifetime=Objects.requireNonNull(maxLifetime);
        if(skew.isNegative() || skew.compareTo(Duration.ofMinutes(2))>0
                || maxLifetime.isNegative() || maxLifetime.isZero()
                || maxLifetime.compareTo(Duration.ofHours(1))>0)
            throw new IllegalArgumentException("Invalid JWT time limits");
    }

    private static RsaKeyResolver staticKey(String id,RSAPublicKey key) {
        required(id);
        Objects.requireNonNull(key);
        if(!supportedKey(key)) throw new IllegalArgumentException("Unsupported RSA key");
        return kid -> id.equals(kid)?key:null;
    }

    static boolean supportedKey(RSAPublicKey key) {
        int bits=key.getModulus().bitLength();
        return bits>=2048 && bits<=4096
                && java.math.BigInteger.valueOf(65537).equals(key.getPublicExponent());
    }

    private static String required(String value) {
        if(value==null || value.isBlank()) throw new IllegalArgumentException("Missing required value");
        return value;
    }

    @Override public SecurityContext authenticate(String token) {
        try {
            if(token==null || token.length()>16384 || !token.matches("[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+"))
                throw new AuthenticationException();
            var jwt=SignedJWT.parse(token);
            var header=jwt.getHeader();
            var type=header.getType();
            if(!JWSAlgorithm.RS256.equals(header.getAlgorithm()) || header.getKeyID()==null || header.getKeyID().isBlank() || header.getKeyID().length()>256
                    || type==null || !Set.of("at+jwt","application/at+jwt").contains(type.toString().toLowerCase(Locale.ROOT))
                    || (header.getCriticalParams()!=null && !header.getCriticalParams().isEmpty())
                    || header.getJWKURL()!=null || header.getJWK()!=null || header.getX509CertURL()!=null || header.getX509CertChain()!=null)
                throw new AuthenticationException();
            RSAPublicKey key=keys.resolve(header.getKeyID());
            if(key==null || !supportedKey(key) || !jwt.verify(new RSASSAVerifier(key))) throw new AuthenticationException();
            var claims=jwt.getJWTClaimsSet();
            if(!issuer.equals(claims.getIssuer()) || !claims.getAudience().contains(audience))
                throw new AuthenticationException();
            String subject=required(claims.getSubject());
            required(claims.getStringClaim("client_id"));
            required(claims.getJWTID());
            Instant now=clock.instant();
            Instant issued=claims.getIssueTime().toInstant();
            Instant expires=claims.getExpirationTime().toInstant();
            if(!expires.isAfter(issued) || Duration.between(issued,expires).compareTo(maxLifetime)>0
                    || issued.isAfter(now.plus(skew)) || !expires.isAfter(now.minus(skew))
                    || claims.getNotBeforeTime()!=null && (claims.getNotBeforeTime().toInstant().isAfter(now.plus(skew))
                    || !claims.getNotBeforeTime().toInstant().isBefore(expires)))
                throw new AuthenticationException();
            String tenantValue=claims.getStringClaim("tenant_id");
            UUID tenant=UUID.fromString(tenantValue);
            if(!tenant.toString().equals(tenantValue)) throw new AuthenticationException();
            var permissions=EnumSet.noneOf(Permission.class);
            String scope=claims.getStringClaim("scope");
            if(scope!=null) {
                var scopes=Arrays.asList(scope.split(" "));
                for(var permission:Permission.values()) if(scopes.contains(permission.scope())) permissions.add(permission);
            }
            return new SecurityContext(subject,new TenantId(tenant),permissions);
        } catch(Exception failure) {
            // Deliberately omit parsing errors and token contents from outward errors.
            throw new AuthenticationException();
        }
    }
}
