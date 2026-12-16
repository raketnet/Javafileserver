package dk.dc.riddler.server.http;

import java.util.Objects;
import java.util.function.LongSupplier;

/** Constant-memory, monotonic token bucket. Shared across protected routes. */
final class RequestRateGate {
    private final int rate,burst;
    private final LongSupplier nanos;
    private double available;
    private long last;

    RequestRateGate(int rate,int burst,LongSupplier nanos) {
        if(rate<1 || burst<1) throw new IllegalArgumentException("Invalid rate limit");
        this.rate=rate;
        this.burst=burst;
        this.nanos=Objects.requireNonNull(nanos);
        available=burst;
        last=nanos.getAsLong();
    }

    synchronized boolean tryAcquire() {
        long now=nanos.getAsLong();
        long elapsed=now-last;
        if(elapsed>0) {
            available=Math.min(burst,available+elapsed*(rate/1_000_000_000.0));
            last=now;
        }
        if(available<1) return false;
        available-=1;
        return true;
    }
}
