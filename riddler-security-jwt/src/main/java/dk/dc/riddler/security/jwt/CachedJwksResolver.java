package dk.dc.riddler.security.jwt;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.*;
import java.security.interfaces.RSAPublicKey;
import java.time.*;
import java.util.*;

/** Bounded, single-flight cache; never serves expired keys on refresh failure. */
public final class CachedJwksResolver implements RsaKeyResolver {
    @FunctionalInterface public interface Source {
        String fetch() throws Exception;
    }
    private final Source source;
    private final Clock clock;
    private final Duration ttl,minRefresh;
    private Map<String,RSAPublicKey> keys=Map.of();
    private Instant expires=Instant.MIN,nextRefresh=Instant.MIN;

    public CachedJwksResolver(Source source,Clock clock,Duration ttl,Duration minRefresh) {
        this.source=Objects.requireNonNull(source);
        this.clock=Objects.requireNonNull(clock);
        this.ttl=Objects.requireNonNull(ttl);
        this.minRefresh=Objects.requireNonNull(minRefresh);
        if(ttl.isZero() || ttl.isNegative() || ttl.compareTo(Duration.ofMinutes(15))>0
                || minRefresh.compareTo(Duration.ofSeconds(1))<0 || minRefresh.compareTo(ttl)>0)
            throw new IllegalArgumentException("Invalid JWKS cache limits");
    }

    @Override public synchronized RSAPublicKey resolve(String kid) throws Exception {
        if(kid==null || kid.isBlank() || kid.length()>256) return null;
        Instant now=clock.instant();
        boolean fresh=now.isBefore(expires);
        if(fresh && keys.containsKey(kid)) return keys.get(kid);
        if(now.isBefore(nextRefresh)) return null;
        nextRefresh=now.plus(minRefresh);
        String json=source.fetch();
        if(json==null || json.length()>65536) throw new IllegalArgumentException("Invalid JWKS size");
        var set=JWKSet.parse(json);
        if(set.getKeys().size()>64) throw new IllegalArgumentException("Too many JWKS keys");
        var replacement=new HashMap<String,RSAPublicKey>();
        var seen=new HashSet<String>();
        for(var jwk:set.getKeys()) {
            String id=jwk.getKeyID();
            if(id!=null && !seen.add(id)) throw new IllegalArgumentException("Duplicate JWKS key ID");
            if(!(jwk instanceof RSAKey rsa) || rsa.isPrivate() || id==null || id.isBlank() || id.length()>256
                    || rsa.getKeyUse()!=null && !KeyUse.SIGNATURE.equals(rsa.getKeyUse())
                    || rsa.getKeyOperations()!=null && !rsa.getKeyOperations().contains(KeyOperation.VERIFY)
                    || rsa.getAlgorithm()!=null && !JWSAlgorithm.RS256.equals(rsa.getAlgorithm())) continue;
            var key=rsa.toRSAPublicKey();
            if(JwtAuthenticator.supportedKey(key)) replacement.put(id,key);
        }
        keys=Map.copyOf(replacement);
        expires=clock.instant().plus(ttl);
        return keys.get(kid);
    }
}
