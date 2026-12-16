package dk.dc.riddler.server.http;

public final class RequestRateException extends RuntimeException {
    public RequestRateException(){super("Request rate exceeded");}
}
