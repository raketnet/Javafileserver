package dk.dc.riddler.server.http;

import dk.dc.riddler.service.security.SecurityContext;
import dk.dc.riddler.service.security.TokenAuthenticator;
import java.util.Objects;
import java.util.concurrent.Semaphore;

/** Per-server fail-fast admission for expensive authentication, including key lookup. */
final class AuthenticationAdmission {
    private final Semaphore permits;
    AuthenticationAdmission(int limit) {
        if(limit<1 || limit>256) throw new IllegalArgumentException("Invalid authentication capacity");
        permits=new Semaphore(limit);
    }
    SecurityContext authenticate(TokenAuthenticator authenticator,String token) {
        Objects.requireNonNull(authenticator);
        if(!permits.tryAcquire()) throw new AuthenticationCapacityException();
        try { return authenticator.authenticate(token); }
        finally { permits.release(); }
    }
}
