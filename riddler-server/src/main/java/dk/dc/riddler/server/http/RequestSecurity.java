package dk.dc.riddler.server.http;

import dk.dc.riddler.service.security.*;
import io.javalin.http.Context;
import java.util.Objects;

/** Authenticate and authorize before parsing request data. */
public final class RequestSecurity {
    private final TokenAuthenticator authenticator;
    private final AuthorizationPolicy policy;

    public RequestSecurity(TokenAuthenticator authenticator, AuthorizationPolicy policy) {
        this.authenticator=Objects.requireNonNull(authenticator);
        this.policy=Objects.requireNonNull(policy);
    }

    public SecurityContext require(Context ctx,Permission permission) {
        var headers=java.util.Collections.list(ctx.req().getHeaders("Authorization"));
        if(headers.size()!=1) throw new AuthenticationException();
        String header=headers.getFirst();
        if(header.length()>16391 || !header.regionMatches(true,0,"Bearer ",0,7))
            throw new AuthenticationException();
        String token=header.substring(7);
        if(token.isEmpty() || token.chars().anyMatch(Character::isWhitespace))
            throw new AuthenticationException();
        SecurityContext identity=authenticator.authenticate(token);
        if(identity==null) throw new AuthenticationException();
        policy.require(identity,permission);
        return identity;
    }
}
