package dk.dc.riddler.server.http;

import dk.dc.riddler.core.cas.TenantId;
import dk.dc.riddler.service.security.*;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AuthenticationAdmissionTest {
    @Test void rejectsExcessWorkAndRecoversPermit() throws Exception {
        var gate=new AuthenticationAdmission(1);
        var entered=new CountDownLatch(1);
        var release=new CountDownLatch(1);
        var identity=new SecurityContext("test",new TenantId(UUID.randomUUID()),Set.of());
        try(var executor=Executors.newVirtualThreadPerTaskExecutor()) {
            var active=executor.submit(()->gate.authenticate(token->{
                entered.countDown();
                try {
                    if(!release.await(5,TimeUnit.SECONDS)) throw new AssertionError("Timed out");
                } catch(InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new AuthenticationException();
                }
                return identity;
            },"test"));
            try {
                assertTrue(entered.await(5,TimeUnit.SECONDS));
                assertThrows(AuthenticationCapacityException.class,()->gate.authenticate(token->{
                    throw new AssertionError("Overload must not call verifier");
                },"test"));
            } finally { release.countDown(); }
            assertSame(identity,active.get(5,TimeUnit.SECONDS));
            assertThrows(AuthenticationException.class,()->gate.authenticate(token->{throw new AuthenticationException();},"test"));
            assertSame(identity,gate.authenticate(token->identity,"test"));
        }
    }
}
