package dk.dc.riddler.server.config;

import java.net.URI;
import java.util.Map;
import java.util.Objects;

/** Explicit deployment security mode. No fallback on invalid configuration. */
public record SecuritySettings(boolean development, String issuer, String audience, URI jwks) {
    public SecuritySettings {
        if(development) {
            if(issuer!=null || audience!=null || jwks!=null)
                throw new IllegalArgumentException("Development mode cannot configure JWT");
        } else {
            if(issuer==null || issuer.isBlank() || audience==null || audience.isBlank())
                throw new IllegalArgumentException("Missing JWT issuer or audience");
            Objects.requireNonNull(jwks,"JWT_JWKS_URI");
            URI issuerUri=URI.create(issuer);
            if(!"https".equalsIgnoreCase(issuerUri.getScheme()) || issuerUri.getHost()==null
                    || issuerUri.getUserInfo()!=null || issuerUri.getFragment()!=null || issuerUri.getQuery()!=null)
                throw new IllegalArgumentException("Invalid JWT issuer");
            if(!"https".equalsIgnoreCase(jwks.getScheme()) || jwks.getHost()==null
                    || jwks.getUserInfo()!=null || jwks.getFragment()!=null)
                throw new IllegalArgumentException("Invalid JWKS URI");
        }
    }

    public static SecuritySettings developmentOnly() {
        return new SecuritySettings(true,null,null,null);
    }

    public static SecuritySettings fromEnvironment(Map<String,String> env) {
        return switch(env.getOrDefault("SECURITY_MODE","jwt")) {
            case "development" -> {
                if(env.containsKey("JWT_ISSUER") || env.containsKey("JWT_AUDIENCE") || env.containsKey("JWT_JWKS_URI"))
                    throw new IllegalArgumentException("Ambiguous security configuration");
                yield developmentOnly();
            }
            case "jwt" -> new SecuritySettings(false,env.get("JWT_ISSUER"),env.get("JWT_AUDIENCE"),
                    URI.create(env.getOrDefault("JWT_JWKS_URI","")));
            default -> throw new IllegalArgumentException("Invalid SECURITY_MODE");
        };
    }

    @Override public String toString(){return development?"SecuritySettings[development]":"SecuritySettings[jwt,redacted]";}
}
