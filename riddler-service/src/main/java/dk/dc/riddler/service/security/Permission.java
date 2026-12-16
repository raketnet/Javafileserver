package dk.dc.riddler.service.security;

public enum Permission {
    READ("files:read"), WRITE("files:write"), DELETE("files:delete");

    private final String scope;
    Permission(String scope) { this.scope=scope; }
    public String scope() { return scope; }
}
