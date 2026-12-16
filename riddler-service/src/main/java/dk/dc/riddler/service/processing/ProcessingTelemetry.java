package dk.dc.riddler.service.processing;

/** Low-cardinality scheduler telemetry. Implementations must not throw. */
@FunctionalInterface
public interface ProcessingTelemetry {
    enum Outcome { IDLE, HANDLED, ERROR }
    ProcessingTelemetry NONE=(outcome,nanos)->{};
    void tick(Outcome outcome,long elapsedNanos);
}
