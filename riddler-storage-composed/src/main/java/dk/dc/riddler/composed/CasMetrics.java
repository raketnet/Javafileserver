package dk.dc.riddler.composed;

import dk.dc.riddler.core.*;
import dk.dc.riddler.service.*;
import dk.dc.riddler.core.cas.CasTelemetry;
import io.micrometer.core.instrument.*;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.TimeUnit;

/** Runtime-owned metrics adapter. No file or tenant identifiers are used as tags. */
final class CasMetrics implements AutoCloseable {
    private static final System.Logger LOG=System.getLogger(CasMetrics.class.getName());
    private final DeduplicationCoordinator coordinator;
    private final MeterRegistry registry;
    private final Timer success, failure, rejected;
    private final Counter bytes, cleaned, pinned, cleanupFailed;
    private final Timer cleanupTime;
    private final Counter downloadBytes;
    private final Timer downloadComplete, downloadPartial, downloadFailure;

    CasMetrics(DeduplicationCoordinator coordinator) {
        this(coordinator,new SimpleMeterRegistry());
    }
    CasMetrics(DeduplicationCoordinator coordinator,MeterRegistry registry) {
        this.coordinator=coordinator;
        this.registry=registry;
        success=uploadTimer("success");
        failure=uploadTimer("failure");
        rejected=uploadTimer("rejected");
        bytes=registry.counter("riddler.cas.upload.bytes");
        cleaned=registry.counter("riddler.cas.cleanup.attempts","outcome","completed");
        pinned=registry.counter("riddler.cas.cleanup.attempts","outcome","pinned");
        cleanupFailed=registry.counter("riddler.cas.cleanup.attempts","outcome","failed");
        downloadBytes=registry.counter("riddler.cas.download.bytes");
        downloadComplete=registry.timer("riddler.cas.download.duration","outcome","eof");
        downloadPartial=registry.timer("riddler.cas.download.duration","outcome","closed_without_eof");
        downloadFailure=registry.timer("riddler.cas.download.duration","outcome","failure");
        cleanupTime=registry.timer("riddler.cas.cleanup.duration");
        Gauge.builder("riddler.cas.upload.active",coordinator,c->c.uploadCapacity().active()).register(registry);
        Gauge.builder("riddler.cas.upload.reserved.bytes",coordinator,c->c.uploadCapacity().reservedBytes()).register(registry);
    }
    static CasTelemetry telemetry(MeterRegistry registry) {
        var timers=new java.util.EnumMap<CasTelemetry.Stage,java.util.EnumMap<CasTelemetry.Outcome,Timer>>(CasTelemetry.Stage.class);
        for(var stage:CasTelemetry.Stage.values()) {
            var outcomes=new java.util.EnumMap<CasTelemetry.Outcome,Timer>(CasTelemetry.Outcome.class);
            for(var outcome:CasTelemetry.Outcome.values())
                outcomes.put(outcome,registry.timer("riddler.cas.stage.duration","stage",stage.name().toLowerCase(java.util.Locale.ROOT),
                        "outcome",outcome.name().toLowerCase(java.util.Locale.ROOT)));
            timers.put(stage,outcomes);
        }
        return (stage,outcome,nanos)->timers.get(stage).get(outcome).record(nanos,TimeUnit.NANOSECONDS);
    }

    private Timer uploadTimer(String outcome) {
        return Timer.builder("riddler.cas.upload.duration").tag("outcome",outcome)
                .publishPercentiles(0.5,0.95,0.99).register(registry);
    }
    FileRecord upload(String name,String type,InputStream input) throws IOException {
        long start=System.nanoTime();
        Timer outcome=failure;
        try {
            var result=coordinator.save(name,type,input);
            outcome=success;
            safely(()->bytes.increment(result.size()));
            return result;
        } catch(UploadCapacityException e) {
            outcome=rejected;
            throw e;
        } finally {
            var timer=outcome;
            safely(()->timer.record(System.nanoTime()-start,TimeUnit.NANOSECONDS));
        }
    }
    InputStream download(java.util.UUID id) throws IOException {
        long start=System.nanoTime();
        InputStream source;
        try { source=coordinator.open(id); }
        catch(IOException | RuntimeException e) {
            safely(()->downloadFailure.record(System.nanoTime()-start,TimeUnit.NANOSECONDS));
            throw e;
        }
        return new java.io.FilterInputStream(source) {
            private boolean eof, failed, finished;
            private long count;
            @Override public int read() throws IOException {
                try {
                    int n=in.read();
                    if(n<0) eof=true; else count++;
                    return n;
                } catch(IOException | RuntimeException e) { failed=true; throw e; }
            }
            @Override public int read(byte[] b,int off,int len) throws IOException {
                try {
                    int n=in.read(b,off,len);
                    if(n<0) eof=true; else count+=n;
                    return n;
                } catch(IOException | RuntimeException e) { failed=true; throw e; }
            }
            @Override public synchronized void close() throws IOException {
                if(finished) return;
                try { super.close(); }
                catch(IOException | RuntimeException e) { failed=true; throw e; }
                finished=true;
                var timer=failed?downloadFailure:eof?downloadComplete:downloadPartial;
                safely(()->downloadBytes.increment(count));
                safely(()->timer.record(System.nanoTime()-start,TimeUnit.NANOSECONDS));
            }
        };
    }

    GarbageCollector.Batch cleanup(int batchSize) throws IOException {
        long start=System.nanoTime();
        try {
            var result=coordinator.cleanupBatch(batchSize);
            safely(()->{
                cleaned.increment(result.completed());
                pinned.increment(result.pinned());
                cleanupFailed.increment(result.failed());
            });
            return result;
        } finally {
            safely(()->cleanupTime.record(System.nanoTime()-start,TimeUnit.NANOSECONDS));
        }
    }
    private static void safely(Runnable action) {
        try { action.run(); }
        catch(RuntimeException e) { LOG.log(System.Logger.Level.WARNING,"Metrics recording failed (details suppressed)"); }
    }
    @Override public void close() { registry.close(); }
}
