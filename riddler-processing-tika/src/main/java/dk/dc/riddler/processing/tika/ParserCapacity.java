package dk.dc.riddler.processing.tika;

import java.util.concurrent.Semaphore;

/** Shared admission budget. Each admitted request reserves one worst-case slot.
 * Not a JVM or OS memory limit. Share one instance across a worker pool.
 */
public final class ParserCapacity {
    private final Semaphore permits;

    public ParserCapacity(int maxConcurrent){
        if(maxConcurrent<1||maxConcurrent>32)throw new IllegalArgumentException("Invalid parser capacity");
        permits=new Semaphore(maxConcurrent);
    }

    boolean tryAcquire(){return permits.tryAcquire();}
    void release(){permits.release();}
}
