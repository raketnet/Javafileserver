package dk.dc.riddler.service.security;

/** Trusted authentication boundary. Never returns an unverified identity. */
@FunctionalInterface
public interface TokenAuthenticator {
    SecurityContext authenticate(String token) throws AuthenticationException;
}
