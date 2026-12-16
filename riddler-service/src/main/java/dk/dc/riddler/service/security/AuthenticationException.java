package dk.dc.riddler.service.security;

/** Generic rejection; never includes token contents or sensitive claims. */
public final class AuthenticationException extends RuntimeException {
    public AuthenticationException() { super("Invalid credentials"); }
}
