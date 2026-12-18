package dk.dc.riddler.service;

import java.io.IOException;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

/** Lifecycle-managed periodic cleanup. Does not own or close the coordinator. */
public final class GarbageCollector implements AutoCloseable {
    private static final System.Logger LOG = System.getLogger(GarbageCollector.class.getName());

    @FunctionalInterface public interface CleanupTask {
        Batch run(int batchSize) throws IOException;
    }

    public record Batch(int completed, int pinned, int failed) {}
    public record Statistics(long runs, long completed, long pinned, long failed, long runFailures) {}

    private final ScheduledExecutorService executor;
    private final CleanupTask task;
    private final int batchSize;
    private final long intervalMillis;
    private final AtomicReference<Statistics> stats =
            new AtomicReference<>(new Statistics(0,0,0,0,0));
    private boolean started;
    private boolean closed;

    public GarbageCollector(CleanupTask task, Duration interval, int batchSize) {
        this.task = Objects.requireNonNull(task);
        this.intervalMillis = Objects.requireNonNull(interval).toMillis();
        if (intervalMillis < 1 || batchSize < 1) throw new IllegalArgumentException("Invalid cleanup settings");
        this.batchSize = batchSize;
        executor = Executors.newSingleThreadScheduledExecutor(r -> {
            var thread = new Thread(r,"riddler-cas-gc");
            thread.setDaemon(true);
            return thread;
        });
    }

    public synchronized void start() {
        if (closed) throw new IllegalStateException("Garbage collector closed");
        if (started) return;
        executor.scheduleWithFixedDelay(this::tick,intervalMillis,intervalMillis,TimeUnit.MILLISECONDS);
        started = true;
    }

    private void tick() {
        try {
            var result = task.run(batchSize);
            stats.updateAndGet(s -> new Statistics(s.runs()+1,s.completed()+result.completed(),
                    s.pinned()+result.pinned(),s.failed()+result.failed(),s.runFailures()));
        } catch (IOException | RuntimeException e) {
            stats.updateAndGet(s -> new Statistics(s.runs()+1,s.completed(),s.pinned(),s.failed(),s.runFailures()+1));
            LOG.log(System.Logger.Level.WARNING,"CAS garbage collection run failed (details suppressed)");
        }
    }

    public Statistics statistics() { return stats.get(); }

    /** Stop before closing storage. On timeout, caller must retain storage ownership. */
    @Override public void close() throws IOException {
        synchronized (this) {
            closed = true;
            executor.shutdown();
        }
        try {
            if (!executor.awaitTermination(30,TimeUnit.SECONDS)) {
                throw new IOException("Garbage collector did not stop; storage must remain open");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while stopping garbage collector",e);
        }
    }
}
