package dk.dc.riddler.composed;

import dk.dc.riddler.core.HttpTelemetry;
import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HttpMetricsTest {
    @Test void recordsBoundedSeriesAndBalancesActiveRequests() {
        var registry = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
        try {
            var metrics = new HttpMetrics(registry);
            var active = registry.get("riddler.http.requests.active").gauge();
            assertEquals(0.0, active.value());
            int expected = HttpTelemetry.Operation.values().length * HttpTelemetry.Status.values().length;
            assertEquals(expected, registry.find("riddler.http.request.duration").timers().size());
            metrics.started();
            metrics.started();
            assertEquals(2.0, active.value());
            metrics.completed(HttpTelemetry.Operation.DOWNLOAD, HttpTelemetry.Status.SUCCESS, 1000000);
            assertEquals(1.0, active.value());
            metrics.completed(HttpTelemetry.Operation.OTHER, HttpTelemetry.Status.CLIENT_ERROR, 2000000);
            assertEquals(0.0, active.value());
            assertEquals(1, registry.get("riddler.http.request.duration")
                    .tags("operation", "download", "status", "success").timer().count());
            assertEquals(1, registry.get("riddler.http.request.duration")
                    .tags("operation", "other", "status", "client_error").timer().count());
            assertEquals(expected, registry.find("riddler.http.request.duration").timers().size());
            String scrape = registry.scrape();
            assertTrue(scrape.contains("riddler_http_request_duration_seconds_count"));
            assertTrue(scrape.contains("riddler_http_requests_active"));
        } finally {
            registry.close();
        }
    }
}
