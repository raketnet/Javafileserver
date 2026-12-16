package dk.dc.riddler.server.http;

import dk.dc.riddler.service.security.Permission;
import java.util.Objects;
import java.util.function.LongSupplier;

/** Bounded diagnostic log volume; separate bucket per fixed enum combination. */
final class RateLimitedSecurityAudit implements SecurityAudit {
    @FunctionalInterface interface Summary {
        void record(Permission permission,Outcome outcome,long suppressed);
    }
    private static final long WINDOW=1_000_000_000L;
    private static final int LIMIT=4;
    private final SecurityAudit sink;
    private final Summary summary;
    private final LongSupplier nanos;
    private final Bucket[][] buckets=new Bucket[Permission.values().length][Outcome.values().length];

    private static final class Bucket {
        long start,suppressed;
        int emitted;
        Bucket(long start){this.start=start;}
    }

    RateLimitedSecurityAudit(SecurityAudit sink,Summary summary,LongSupplier nanos) {
        this.sink=Objects.requireNonNull(sink);
        this.summary=Objects.requireNonNull(summary);
        this.nanos=Objects.requireNonNull(nanos);
    }

    @Override public synchronized void record(Permission permission,Outcome outcome) {
        long now=nanos.getAsLong();
        int p=permission.ordinal(),o=outcome.ordinal();
        var bucket=buckets[p][o];
        if(bucket==null) buckets[p][o]=bucket=new Bucket(now);
        if(now-bucket.start>=WINDOW) {
            long suppressed=bucket.suppressed;
            bucket.start=now;
            bucket.suppressed=0;
            bucket.emitted=0;
            if(suppressed>0) summary.record(permission,outcome,suppressed);
        }
        if(bucket.emitted<LIMIT) {
            bucket.emitted++;
            sink.record(permission,outcome);
        } else if(bucket.suppressed<Long.MAX_VALUE) bucket.suppressed++;
    }
}
