package dk.dc.riddler.server.http;

/** Authentication admission exhausted; no credentials or request details. */
public final class AuthenticationCapacityException extends RuntimeException {
    public AuthenticationCapacityException() { super("Authentication capacity exhausted"); }
}
