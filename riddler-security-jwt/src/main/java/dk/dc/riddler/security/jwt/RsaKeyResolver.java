package dk.dc.riddler.security.jwt;

import java.security.interfaces.RSAPublicKey;

/** Trusted issuer-specific verification key source. Null means unknown key. */
@FunctionalInterface
public interface RsaKeyResolver {
    RSAPublicKey resolve(String keyId) throws Exception;
}
