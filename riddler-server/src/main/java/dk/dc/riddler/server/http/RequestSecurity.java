package dk.dc.riddler.server.http;

import dk.dc.riddler.service.security.*;
import io.javalin.http.Context;
import java.util.Objects;

/** Authenticate and authorize before parsing request data. */
public final class RequestSecurity {
    private final TokenAuthenticator authenticator;
    private final AuthorizationPolicy policy;
    private final SecurityAudit audit;
    private final RequestRateGate rate;
    private final AuthenticationAdmission admission=new AuthenticationAdmission(16);

    public RequestSecurity(TokenAuthenticator authenticator, AuthorizationPolicy policy) {
        this(authenticator,policy,SecurityAudit.logging());
    }

    public RequestSecurity(TokenAuthenticator authenticator, AuthorizationPolicy policy, SecurityAudit audit) {
        this(authenticator,policy,audit,new RequestRateGate(100,200,System::nanoTime));
    }

    RequestSecurity(TokenAuthenticator authenticator, AuthorizationPolicy policy, SecurityAudit audit, RequestRateGate rate) {
        this.rate=Objects.requireNonNull(rate);
        this.audit=Objects.requireNonNull(audit);
        this.authenticator=Objects.requireNonNull(authenticator);
        this.policy=Objects.requireNonNull(policy);
    }

    public SecurityContext require(Context ctx,Permission permission) {
        try {
            if(!rate.tryAcquire()) throw new RequestRateException();
            var identity=authenticate(ctx);
            policy.require(identity,permission);
            record(permission,SecurityAudit.Outcome.GRANTED);
            return identity;
        } catch(RequestRateException e) {
            record(permission,SecurityAudit.Outcome.RATE_LIMITED);
            throw e;
        } catch(AuthenticationCapacityException e) {
            record(permission,SecurityAudit.Outcome.OVERLOADED);
            throw e;
        } catch(AuthenticationException e) {
            record(permission,SecurityAudit.Outcome.INVALID_CREDENTIALS);
            throw e;
        } catch(AccessDeniedException e) {
            record(permission,SecurityAudit.Outcome.DENIED);
            throw e;
        }
    }

    private void record(Permission permission,SecurityAudit.Outcome outcome) {
        try { audit.record(permission,outcome); }
        catch(RuntimeException ignored) {
            // Diagnostics must not change authorization decisions.
        }
    }

    private SecurityContext authenticate(Context ctx) {
        var headers=java.util.Collections.list(ctx.req().getHeaders("Authorization"));
        if(headers.size()!=1) throw new AuthenticationException();
        String header=headers.getFirst();
        if(header.length()>16391 || !header.regionMatches(true,0,"Bearer ",0,7))
            throw new AuthenticationException();
        String token=header.substring(7);
        if(token.isEmpty() || token.chars().anyMatch(Character::isWhitespace))
            throw new AuthenticationException();
        SecurityContext identity=admission.authenticate(authenticator,token);
        if(identity==null) throw new AuthenticationException();
        return identity;
    }
}
