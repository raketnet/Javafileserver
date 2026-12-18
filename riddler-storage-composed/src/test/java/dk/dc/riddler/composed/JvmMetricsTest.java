package dk.dc.riddler.composed;

import io.micrometer.core.instrument.binder.jvm.JvmGcMetrics;
import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class JvmMetricsTest {
    @Test void exposesJvmMetricsAcrossRepeatedRegistryLifecycles() {
        for(int i=0;i<3;i++) {
            var registry=new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
            try(var gc=new JvmGcMetrics()) {
                CasRuntime.bindJvmMetrics(registry,gc);
                assertFalse(registry.find("jvm.memory.used").gauges().isEmpty());
                assertTrue(registry.get("jvm.threads.live").gauge().value()>0);
                assertTrue(registry.get("system.cpu.count").gauge().value()>0);
                String scrape=registry.scrape();
                assertTrue(scrape.contains("jvm_memory_used_bytes"));
                assertTrue(scrape.contains("jvm_threads_live_threads"));
                assertTrue(scrape.contains("system_cpu_count"));
            } finally {
                registry.close();
            }
        }
    }
}
