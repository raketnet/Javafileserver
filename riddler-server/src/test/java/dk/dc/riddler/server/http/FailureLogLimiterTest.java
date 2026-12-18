package dk.dc.riddler.server.http;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FailureLogLimiterTest {
    @Test void limitsRepeatedFailuresAndReportsSuppression() {
        var clock = new AtomicLong();
        var emitted = new AtomicInteger();
        List<Long> summaries = new ArrayList<>();
        var limiter = new FailureLogLimiter(clock::get, emitted::incrementAndGet, summaries::add);
        for (int i = 0; i < 10; i++) limiter.record();
        assertEquals(4, emitted.get());
        assertTrue(summaries.isEmpty());
        clock.set(1_000_000_000L);
        limiter.record();
        assertEquals(5, emitted.get());
        assertEquals(List.of(6L), summaries);
    }

    @Test void failedLoggingCannotPropagateToRequestHandler() {
        var clock = new AtomicLong();
        var limiter = new FailureLogLimiter(clock::get,
                () -> { throw new IllegalStateException("sink unavailable"); },
                count -> { throw new IllegalStateException("sink unavailable"); });
        for (int i = 0; i < 10; i++) assertDoesNotThrow(limiter::record);
        clock.set(1_000_000_000L);
        assertDoesNotThrow(limiter::record);
    }
}
