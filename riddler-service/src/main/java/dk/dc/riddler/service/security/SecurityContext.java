package dk.dc.riddler.service.security;

import dk.dc.riddler.core.cas.TenantId;
import java.util.Objects;
import java.util.Set;

/** Identity supplied by a trusted authentication boundary, not a token validator. */
public record SecurityContext(String subject, TenantId tenant, Set<Permission> permissions) {
    public SecurityContext {
        if(subject==null || subject.isBlank()) throw new IllegalArgumentException("Missing subject");
        Objects.requireNonNull(tenant,"tenant");
        permissions=Set.copyOf(permissions);
    }

    /** Do not accidentally log subject or claims. */
    @Override public String toString() { return "SecurityContext[redacted]"; }
}
