package dk.dc.riddler.composed;

import dk.dc.riddler.service.processing.ProcessingTelemetry.Outcome;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ProcessingMetricsTest {
    @Test void recordsOnlyFixedOutcomeSeries(){
        var registry=new SimpleMeterRegistry();
        try{
            var metrics=new ProcessingMetrics(registry);
            metrics.tick(Outcome.HANDLED,1000);
            metrics.tick(Outcome.ERROR,2000);
            assertEquals(1,registry.get("riddler.processing.tick").tag("outcome","handled").timer().count());
            assertEquals(1,registry.get("riddler.processing.tick").tag("outcome","error").timer().count());
            assertEquals(0,registry.get("riddler.processing.tick").tag("outcome","idle").timer().count());
            metrics.transition(dk.dc.riddler.service.processing.ProcessingTelemetry.Transition.COMPLETED);
            metrics.transition(dk.dc.riddler.service.processing.ProcessingTelemetry.Transition.FENCED);
            assertEquals(1,registry.get("riddler.processing.transition").tag("outcome","completed").counter().count());
            assertEquals(1,registry.get("riddler.processing.transition").tag("outcome","fenced").counter().count());
            assertEquals(8,registry.getMeters().size());
        }finally{registry.close();}
    }
}
