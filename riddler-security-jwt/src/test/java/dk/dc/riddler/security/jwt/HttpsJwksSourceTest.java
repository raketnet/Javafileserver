package dk.dc.riddler.security.jwt;

import java.net.URI;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Flow;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HttpsJwksSourceTest {
    @Test void rejectsUntrustedEndpointShapes(){
        for(String url:List.of("http://issuer.example/keys","https://user@issuer.example/keys",
                "https://issuer.example/keys#fragment","https:/keys")){
            assertThrows(IllegalArgumentException.class,()->new HttpsJwksSource(URI.create(url),Duration.ofSeconds(1)));
        }
        assertThrows(IllegalArgumentException.class,()->new HttpsJwksSource(
                URI.create("https://issuer.example/keys"),Duration.ofSeconds(11)));
    }

    @Test void boundsBodyDuringStreaming() throws Exception {
        var body=new HttpsJwksSource.LimitedBody();
        class Subscription implements Flow.Subscription {
            boolean cancelled;
            public void request(long count){}
            public void cancel(){cancelled=true;}
        }
        var subscription=new Subscription();
        body.onSubscribe(subscription);
        body.onNext(List.of(ByteBuffer.allocate(65536)));
        body.onNext(List.of(ByteBuffer.allocate(1)));
        assertTrue(subscription.cancelled);
        assertThrows(ExecutionException.class,()->body.getBody().toCompletableFuture().get());

        var valid=new HttpsJwksSource.LimitedBody();
        valid.onSubscribe(new Subscription());
        valid.onNext(List.of(ByteBuffer.wrap(new byte[]{1,2,3})));
        valid.onComplete();
        assertArrayEquals(new byte[]{1,2,3},valid.getBody().toCompletableFuture().get());
    }
}
