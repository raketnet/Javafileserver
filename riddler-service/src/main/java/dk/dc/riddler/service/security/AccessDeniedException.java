package dk.dc.riddler.service.security;

/** Deliberately does not disclose tenant, identity or resource existence. */
public final class AccessDeniedException extends RuntimeException {
    public AccessDeniedException() { super("Access denied"); }
}
