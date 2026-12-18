package dk.dc.riddler.composed;

import dk.dc.riddler.service.GarbageCollector;
import io.micrometer.core.instrument.MeterRegistry;
import java.io.IOException;
import java.util.concurrent.TimeUnit;

/** Independent remote sweep measurements; completed means acknowledged delete attempt, not reclaimed object. */
final class ReconciliationMetrics {
    private ReconciliationMetrics() {}
    static GarbageCollector.CleanupTask instrument(MeterRegistry registry,GarbageCollector.CleanupTask task) {
        var duration=registry.timer("riddler.cas.reconciliation.duration");
        var completed=registry.counter("riddler.cas.reconciliation.attempts","outcome","completed");
        var failed=registry.counter("riddler.cas.reconciliation.attempts","outcome","failed");
        var errors=registry.counter("riddler.cas.reconciliation.run.failures");
        return limit -> {
            long start=System.nanoTime();
            try {
                var result=task.run(limit);
                safely(()->{completed.increment(result.completed());failed.increment(result.failed());});
                return result;
            } catch(IOException | RuntimeException e) {
                safely(errors::increment);
                throw e;
            } finally { safely(()->duration.record(System.nanoTime()-start,TimeUnit.NANOSECONDS)); }
        };
    }
    private static void safely(Runnable action) {
        try { action.run(); }
        catch(RuntimeException e) {
            System.getLogger(ReconciliationMetrics.class.getName()).log(System.Logger.Level.WARNING,"Reconciliation metrics failed (details suppressed)");
        }
    }
}
