package dk.dc.riddler.core;

/**
 * Optional composition capability exposing a runtime-owned telemetry sink.
 * Consumers borrow the sink; they do not close it or own its registry.
 * Storage adapters and application services do not consume this HTTP port.
 */
public interface HttpTelemetrySource {
    HttpTelemetry httpTelemetry();
}
