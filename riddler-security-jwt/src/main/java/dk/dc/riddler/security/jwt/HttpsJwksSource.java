package dk.dc.riddler.security.jwt;

import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.*;
import java.util.concurrent.Flow;

/** Trusted HTTPS endpoint; no redirects, bounded bytes and overall request deadline. */
public final class HttpsJwksSource implements CachedJwksResolver.Source {
    private static final int MAX_BYTES=65536;
    private final URI endpoint;
    private final HttpClient client;
    private final Duration timeout;

    public HttpsJwksSource(URI endpoint,Duration timeout) {
        this(endpoint,timeout,null);
    }

    /** Test seam for a dedicated trust store; production uses JVM default TLS trust. */
    HttpsJwksSource(URI endpoint,Duration timeout,javax.net.ssl.SSLContext trust) {
        this.endpoint=Objects.requireNonNull(endpoint);
        this.timeout=Objects.requireNonNull(timeout);
        if(!"https".equalsIgnoreCase(endpoint.getScheme()) || endpoint.getHost()==null
                || endpoint.getUserInfo()!=null || endpoint.getFragment()!=null
                || endpoint.getPort()==0 || endpoint.getPort()>65535)
            throw new IllegalArgumentException("Invalid trusted JWKS endpoint");
        if(timeout.compareTo(Duration.ofMillis(100))<0 || timeout.compareTo(Duration.ofSeconds(10))>0)
            throw new IllegalArgumentException("Invalid JWKS timeout");
        var builder=HttpClient.newBuilder().connectTimeout(timeout)
                .followRedirects(HttpClient.Redirect.NEVER);
        if(trust!=null) builder.sslContext(trust);
        this.client=builder.build();
    }

    @Override public String fetch() throws Exception {
        var request=HttpRequest.newBuilder(endpoint).timeout(timeout)
                .header("Accept","application/jwk-set+json, application/json").GET().build();
        var pending=client.sendAsync(request,info->new LimitedBody());
        try {
            var response=pending.get(timeout.toMillis(),TimeUnit.MILLISECONDS);
            if(response.statusCode()!=200) throw new IOException("JWKS request rejected");
            return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(response.body())).toString();
        } catch(InterruptedException e) {
            pending.cancel(true);
            Thread.currentThread().interrupt();
            throw new IOException("JWKS request interrupted");
        } catch(ExecutionException | TimeoutException e) {
            pending.cancel(true);
            throw new IOException("JWKS request failed");
        }
    }

    /** Cancels oversized responses while receiving, rather than after buffering. */
    static final class LimitedBody implements HttpResponse.BodySubscriber<byte[]> {
        private final CompletableFuture<byte[]> result=new CompletableFuture<>();
        private final java.io.ByteArrayOutputStream bytes=new java.io.ByteArrayOutputStream();
        private Flow.Subscription subscription;

        @Override public CompletionStage<byte[]> getBody(){return result;}
        @Override public void onSubscribe(Flow.Subscription value){
            subscription=value;
            value.request(1);
        }
        @Override public void onNext(List<ByteBuffer> buffers){
            for(var buffer:buffers){
                if(buffer.remaining()>MAX_BYTES-bytes.size()){
                    subscription.cancel();
                    result.completeExceptionally(new IOException("JWKS response too large"));
                    return;
                }
                byte[] chunk=new byte[buffer.remaining()];
                buffer.get(chunk);
                bytes.writeBytes(chunk);
            }
            subscription.request(1);
        }
        @Override public void onError(Throwable error){result.completeExceptionally(error);}
        @Override public void onComplete(){result.complete(bytes.toByteArray());}
    }
}
