package dk.dc.riddler.core;

/** Optional capability borrowing a telemetry sink for the lifetime of the runtime. */
public interface HttpTelemetrySource {
    HttpTelemetry httpTelemetry();
}
