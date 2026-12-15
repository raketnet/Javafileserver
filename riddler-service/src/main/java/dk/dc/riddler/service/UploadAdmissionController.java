package dk.dc.riddler.service;

import java.io.IOException;
import java.time.Duration;
import java.util.Objects;

/**
 * Fail-fast admission for upload operations. Each permit reserves the configured
 * worst-case candidate size until publication or compensation completes.
 * Not a total disk quota: retired candidates and existing content are separate.
 */
final class UploadAdmissionController {
    private final int maxConcurrent;
    private final long maxBytes;
    private final long bytesPerUpload;
    private int active;
    private long reservedBytes;
    private boolean accepting = true;

    UploadAdmissionController(int maxConcurrent,long maxBytes,long bytesPerUpload) {
        if(maxConcurrent<1 || bytesPerUpload<1 || maxBytes<bytesPerUpload)
            throw new IllegalArgumentException("Invalid upload admission limits");
        this.maxConcurrent=maxConcurrent;
        this.maxBytes=maxBytes;
        this.bytesPerUpload=bytesPerUpload;
    }

    synchronized Permit acquire() throws IOException {
        if(!accepting) throw new dk.dc.riddler.core.UploadCapacityException();
        if(active>=maxConcurrent || bytesPerUpload>maxBytes-reservedBytes)
            throw new dk.dc.riddler.core.UploadCapacityException();
        active++;
        reservedBytes+=bytesPerUpload;
        return new Permit();
    }

    synchronized void stopAdmission() {
        accepting=false;
        notifyAll();
    }

    /** Must be called without holding the coordinator's publication monitor. */
    synchronized boolean awaitDrained(Duration timeout) throws InterruptedException {
        Objects.requireNonNull(timeout);
        long remaining=timeout.toNanos();
        if(remaining<0) throw new IllegalArgumentException("Negative timeout");
        long start=System.nanoTime();
        while(active!=0 && remaining>0) {
            java.util.concurrent.TimeUnit.NANOSECONDS.timedWait(this,remaining);
            remaining=timeout.toNanos()-(System.nanoTime()-start);
        }
        return active==0;
    }

    synchronized Snapshot snapshot() {
        return new Snapshot(active,reservedBytes,accepting);
    }

    record Snapshot(int active,long reservedBytes,boolean accepting) {}

    final class Permit implements AutoCloseable {
        private boolean released;
        @Override public void close() {
            synchronized(UploadAdmissionController.this) {
                if(released) return;
                released=true;
                active--;
                reservedBytes-=bytesPerUpload;
                UploadAdmissionController.this.notifyAll();
            }
        }
    }
}
