package dk.dc.riddler.service.security;

import dk.dc.riddler.core.cas.TenantId;
import java.util.Objects;

/** Fixed deployment tenant; explicit grants only. */
public final class AuthorizationPolicy {
    private final TenantId tenant;

    public AuthorizationPolicy(TenantId tenant) {
        this.tenant=Objects.requireNonNull(tenant);
    }

    public void require(SecurityContext identity,Permission permission) {
        Objects.requireNonNull(permission);
        if(identity==null || !tenant.equals(identity.tenant()) || !identity.permissions().contains(permission))
            throw new AccessDeniedException();
    }
}
