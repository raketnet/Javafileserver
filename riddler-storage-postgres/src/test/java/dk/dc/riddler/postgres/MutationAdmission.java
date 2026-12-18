package dk.dc.riddler.postgres;

import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Experimental process-local mutation admission primitive.
 * No JDBC or HTTP dependencies. Not wired into the production catalog.
 */
final class MutationAdmission {
    private final Semaphore permits;
    private final Semaphore slots;
    private final long waitNanos;

    MutationAdmission(int active, int queued, Duration maxWait) {
        Objects.requireNonNull(maxWait);
        if (active < 1 || queued < 0 || maxWait.isNegative()
                || maxWait.compareTo(Duration.ofMinutes(1)) > 0) {
            throw new IllegalArgumentException("Invalid admission bounds");
        }
        permits = new Semaphore(active, true);
        slots = new Semaphore(Math.addExact(active, queued), true);
        waitNanos = maxWait.toNanos();
    }

    /** Empty means admission is unavailable. Interruptions propagate unchanged. */
    Optional<Permit> acquire() throws InterruptedException {
        if (!slots.tryAcquire()) return Optional.empty();
        boolean acquired = false;
        try {
            acquired = permits.tryAcquire(waitNanos, TimeUnit.NANOSECONDS);
            return acquired ? Optional.of(new Permit()) : Optional.empty();
        } finally {
            if (!acquired) slots.release();
        }
    }

    final class Permit implements AutoCloseable {
        private final AtomicBoolean closed = new AtomicBoolean();
        private Permit() {}
        @Override public void close() {
            if (closed.compareAndSet(false, true)) {
                permits.release();
                slots.release();
            }
        }
    }
}
