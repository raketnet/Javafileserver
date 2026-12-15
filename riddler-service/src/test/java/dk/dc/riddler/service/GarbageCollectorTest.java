package dk.dc.riddler.service;

import org.junit.jupiter.api.Test;
import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class GarbageCollectorTest {
    @Test void retriesFailedRunAndStopsBeforeReturning() throws Exception {
        var calls = new AtomicInteger();
        var recovered = new CountDownLatch(1);
        var collector = new GarbageCollector(batch -> {
            assertEquals(7,batch);
            if (calls.incrementAndGet()==1) throw new IOException("Injected failure");
            recovered.countDown();
            return new GarbageCollector.Batch(2,1,1);
        },Duration.ofMillis(10),7);
        try (collector) {
            collector.start();
            collector.start();
            assertTrue(recovered.await(5,TimeUnit.SECONDS));
        }
        var stats = collector.statistics();
        assertEquals(1,stats.runFailures());
        assertTrue(stats.completed()>=2);
        assertEquals(stats.completed()/2,stats.pinned());
        assertEquals(stats.pinned(),stats.failed());
        assertThrows(IllegalStateException.class,collector::start);
        collector.close();
    }

    @Test void validatesSettingsAndCanCloseWithoutStarting() throws Exception {
        GarbageCollector.CleanupTask task = n -> new GarbageCollector.Batch(0,0,0);
        assertThrows(IllegalArgumentException.class,()->new GarbageCollector(task,Duration.ZERO,1));
        assertThrows(IllegalArgumentException.class,()->new GarbageCollector(task,Duration.ofSeconds(1),0));
        try(var collector = new GarbageCollector(task,Duration.ofSeconds(1),1)) {
            assertEquals(0,collector.statistics().runs());
        }
    }
}
