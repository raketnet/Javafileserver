package dk.dc.riddler.composed;

import dk.dc.riddler.service.processing.ProcessingTelemetry.Outcome;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ProcessingMetricsTest {
    @Test void recordsOnlyFixedOutcomeSeries(){
        try(var registry=new SimpleMeterRegistry()){
            var metrics=new ProcessingMetrics(registry);
            metrics.tick(Outcome.HANDLED,1000);
            metrics.tick(Outcome.ERROR,2000);
            assertEquals(1,registry.get("riddler.processing.tick").tag("outcome","handled").timer().count());
            assertEquals(1,registry.get("riddler.processing.tick").tag("outcome","error").timer().count());
            assertEquals(0,registry.get("riddler.processing.tick").tag("outcome","idle").timer().count());
            assertEquals(3,registry.getMeters().size());
        }
    }
}
