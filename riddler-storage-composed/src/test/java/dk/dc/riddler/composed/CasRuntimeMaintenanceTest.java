package dk.dc.riddler.composed;

import dk.dc.riddler.service.GarbageCollector;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class CasRuntimeMaintenanceTest {
    @Test void attemptsBothStopsEvenOnFailure() {
        var calls=new AtomicInteger();
        var error=assertThrows(IOException.class,()->CasRuntime.stopWorkers(
            ()->{calls.incrementAndGet();throw new IOException("first");},
            ()->{calls.incrementAndGet();throw new IOException("second");}));
        assertEquals(2,calls.get());
        assertEquals(1,error.getSuppressed().length);
    }

    @Test void recordsIndependentSweepMetricsAndPreservesFailures() throws Exception {
        var registry=new SimpleMeterRegistry();
        try {
            var task=ReconciliationMetrics.instrument(registry,n->new GarbageCollector.Batch(2,0,1));
            assertEquals(2,task.run(3).completed());
            assertEquals(2.0,registry.get("riddler.cas.reconciliation.attempts").tag("outcome","completed").counter().count());
            assertEquals(1.0,registry.get("riddler.cas.reconciliation.attempts").tag("outcome","failed").counter().count());
            var failing=ReconciliationMetrics.instrument(registry,n->{throw new IOException("failure");});
            assertThrows(IOException.class,()->failing.run(3));
            assertEquals(1.0,registry.get("riddler.cas.reconciliation.run.failures").counter().count());
            assertEquals(2,registry.get("riddler.cas.reconciliation.duration").timer().count());
        } finally { registry.close(); }
    }
}
