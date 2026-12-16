package dk.dc.riddler.server.http;

import dk.dc.riddler.service.security.Permission;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RequestRateGateTest {
    @Test void burstRefillAndBoundedCapacity(){
        var now=new AtomicLong();
        var gate=new RequestRateGate(2,3,now::get);
        for(int i=0;i<3;i++) assertTrue(gate.tryAcquire());
        assertFalse(gate.tryAcquire());
        now.addAndGet(499_000_000);
        assertFalse(gate.tryAcquire());
        now.addAndGet(1_000_001);
        assertTrue(gate.tryAcquire());
        assertFalse(gate.tryAcquire());
        now.addAndGet(100_000_000_000L);
        for(int i=0;i<3;i++) assertTrue(gate.tryAcquire());
        assertFalse(gate.tryAcquire());
    }

    @Test void limitsLogsAndSeparatesDecisionCategories(){
        var now=new AtomicLong();
        var emitted=new AtomicInteger();
        var suppressed=new AtomicLong();
        var audit=new RateLimitedSecurityAudit((p,o)->emitted.incrementAndGet(),
                (p,o,n)->suppressed.addAndGet(n),now::get);
        for(int i=0;i<100;i++) audit.record(Permission.READ,SecurityAudit.Outcome.INVALID_CREDENTIALS);
        assertEquals(4,emitted.get());
        audit.record(Permission.READ,SecurityAudit.Outcome.GRANTED);
        assertEquals(5,emitted.get());
        now.addAndGet(1_000_000_000L);
        audit.record(Permission.READ,SecurityAudit.Outcome.INVALID_CREDENTIALS);
        assertEquals(96,suppressed.get());
        assertEquals(6,emitted.get());
    }
}
