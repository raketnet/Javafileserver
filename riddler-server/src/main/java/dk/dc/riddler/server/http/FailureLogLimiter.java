package dk.dc.riddler.server.http;

import java.util.Objects;
import java.util.function.LongConsumer;
import java.util.function.LongSupplier;

/** Constant-memory, per-server diagnostic limiter. Never accepts request values. */
final class FailureLogLimiter {
    private static final long WINDOW = 1_000_000_000L;
    private static final int LIMIT = 4;
    private final LongSupplier clock;
    private final Runnable emit;
    private final LongConsumer summary;
    private long start;
    private int emitted;
    private long suppressed;
    private boolean initialized;

    FailureLogLimiter(LongSupplier clock, Runnable emit, LongConsumer summary) {
        this.clock = Objects.requireNonNull(clock);
        this.emit = Objects.requireNonNull(emit);
        this.summary = Objects.requireNonNull(summary);
    }

    synchronized void record() {
        long now = clock.getAsLong();
        if (!initialized || now - start >= WINDOW) {
            long previous = suppressed;
            initialized = true;
            start = now;
            emitted = 0;
            suppressed = 0;
            if (previous != 0) {
                try { summary.accept(previous); } catch (RuntimeException ignored) {}
            }
        }
        if (emitted < LIMIT) {
            emitted++;
            try { emit.run(); } catch (RuntimeException ignored) {}
        } else if (suppressed < Long.MAX_VALUE) {
            suppressed++;
        }
    }
}
