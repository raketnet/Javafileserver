package dk.dc.riddler.composed;

import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import org.junit.jupiter.api.Test;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import static org.junit.jupiter.api.Assertions.*;

class MetricsEndpointTest {
    @Test void exposesPrometheusMetricsAndRejectsOtherRoutes() throws Exception {
        var registry=new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
        try {
            registry.counter("riddler.test.events").increment(2);
            try(var endpoint=MetricsEndpoint.start(0,registry::scrape);
                var client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build()) {
                var base="http://127.0.0.1:"+endpoint.port();
                var request=HttpRequest.newBuilder(URI.create(base+"/metrics")).timeout(Duration.ofSeconds(3)).build();
                var response=client.send(request,HttpResponse.BodyHandlers.ofString());
                assertEquals(200,response.statusCode());
                assertTrue(response.body().contains("riddler_test_events_total 2.0"));
                var wrong=HttpRequest.newBuilder(URI.create(base+"/metrics/other")).timeout(Duration.ofSeconds(3)).build();
                assertEquals(404,client.send(wrong,HttpResponse.BodyHandlers.discarding()).statusCode());
                var post=HttpRequest.newBuilder(URI.create(base+"/metrics")).timeout(Duration.ofSeconds(3))
                        .POST(HttpRequest.BodyPublishers.noBody()).build();
                assertEquals(405,client.send(post,HttpResponse.BodyHandlers.discarding()).statusCode());
            }
        } finally { registry.close(); }
    }
}
