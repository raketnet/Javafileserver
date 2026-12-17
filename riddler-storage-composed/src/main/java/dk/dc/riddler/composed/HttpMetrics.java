package dk.dc.riddler.composed;

import dk.dc.riddler.core.HttpTelemetry;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.util.EnumMap;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

final class HttpMetrics implements HttpTelemetry {
    private final AtomicLong active = new AtomicLong();
    private final EnumMap<Operation, EnumMap<Status, Timer>> timers = new EnumMap<>(Operation.class);

    HttpMetrics(MeterRegistry registry) {
        Gauge.builder("riddler.http.requests.active", active, AtomicLong::doubleValue).register(registry);
        for (var operation : Operation.values()) {
            var outcomes = new EnumMap<Status, Timer>(Status.class);
            for (var status : Status.values()) {
                outcomes.put(status, registry.timer("riddler.http.request.duration",
                        "operation", operation.name().toLowerCase(Locale.ROOT),
                        "status", status.name().toLowerCase(Locale.ROOT)));
            }
            timers.put(operation, outcomes);
        }
    }

    @Override public void started() { active.incrementAndGet(); }

    @Override public void completed(Operation operation, Status status, long nanos) {
        active.decrementAndGet();
        timers.get(operation).get(status).record(nanos, TimeUnit.NANOSECONDS);
    }
}
