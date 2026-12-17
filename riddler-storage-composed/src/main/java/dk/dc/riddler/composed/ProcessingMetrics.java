package dk.dc.riddler.composed;

import dk.dc.riddler.service.processing.ProcessingTelemetry;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.Counter;
import java.util.EnumMap;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/** Fixed outcome labels only: never tenant, file, revision or exception labels. */
final class ProcessingMetrics implements ProcessingTelemetry {
    private final EnumMap<Outcome,Timer> timers=new EnumMap<>(Outcome.class);
    private final EnumMap<Transition,Counter> transitions=new EnumMap<>(Transition.class);
    ProcessingMetrics(MeterRegistry registry){
        for(var transition:Transition.values())
            transitions.put(transition,Counter.builder("riddler.processing.transition")
                    .tag("outcome",transition.name().toLowerCase(Locale.ROOT)).register(registry));
        for(var outcome:Outcome.values())
            timers.put(outcome,Timer.builder("riddler.processing.tick")
                    .description("Processing slot poll duration; handled includes failed or fenced jobs")
                    .tag("outcome",outcome.name().toLowerCase(Locale.ROOT)).register(registry));
    }
    @Override public void transition(Transition transition){transitions.get(transition).increment();}
    @Override public void tick(Outcome outcome,long elapsedNanos){
        timers.get(outcome).record(elapsedNanos,TimeUnit.NANOSECONDS);
    }
}
