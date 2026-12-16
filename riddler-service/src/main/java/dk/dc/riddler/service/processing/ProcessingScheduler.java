package dk.dc.riddler.service.processing;

import java.io.IOException;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/** Fixed worker slots, no prefetched jobs. Does not own shared storage or repository. */
public final class ProcessingScheduler implements AutoCloseable {
    private static final System.Logger LOG=System.getLogger(ProcessingScheduler.class.getName());

    @FunctionalInterface
    interface Slot { boolean runOnce() throws IOException; }

    private final List<Slot> slots;
    private final ScheduledThreadPoolExecutor executor;
    private final long intervalMillis,shutdownMillis;
    private boolean started,closed;

    public ProcessingScheduler(List<ProcessingWorker> workers,Duration interval,Duration shutdownTimeout){
        this(toSlots(workers),interval,shutdownTimeout,true);
    }

    private static List<Slot> toSlots(List<ProcessingWorker> workers){
        var copy=List.copyOf(workers);
        var distinct=Collections.newSetFromMap(new IdentityHashMap<ProcessingWorker,Boolean>());
        for(var worker:copy)if(!distinct.add(worker))
            throw new IllegalArgumentException("Duplicate processing worker");
        return copy.stream().map(w->(Slot)w::runOnce).toList();
    }

    private ProcessingScheduler(List<Slot> slots,Duration interval,Duration shutdownTimeout,boolean ignored){
        this.slots=List.copyOf(slots);
        if(slots.isEmpty()||slots.size()>32
                ||interval.compareTo(Duration.ofMillis(10))<0||interval.compareTo(Duration.ofMinutes(1))>0
                ||shutdownTimeout.compareTo(Duration.ofMillis(1))<0||shutdownTimeout.compareTo(Duration.ofMinutes(5))>0)
            throw new IllegalArgumentException("Invalid processing scheduler settings");
        intervalMillis=interval.toMillis();shutdownMillis=shutdownTimeout.toMillis();
        var counter=new AtomicInteger();
        executor=new ScheduledThreadPoolExecutor(slots.size(),r->{
            var t=new Thread(r,"riddler-processing-"+counter.incrementAndGet());
            t.setDaemon(true);
            return t;
        });
        executor.setContinueExistingPeriodicTasksAfterShutdownPolicy(false);
        executor.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
        executor.setRemoveOnCancelPolicy(true);
    }

    static ProcessingScheduler forTest(List<Slot> slots,Duration interval,Duration shutdownTimeout){
        return new ProcessingScheduler(slots,interval,shutdownTimeout,true);
    }

    public synchronized void start(){
        if(closed)throw new IllegalStateException("Processing scheduler closed");
        if(started)return;
        started=true;
        for(var slot:slots)executor.scheduleWithFixedDelay(()->tick(slot),0,intervalMillis,TimeUnit.MILLISECONDS);
    }

    private void tick(Slot slot){
        try{slot.runOnce();}
        catch(IOException|RuntimeException failure){
            // Do not leak processor configuration, metadata or content.
            LOG.log(System.Logger.Level.WARNING,"Processing slot failed (details suppressed)");
        }
    }

    /** Stop scheduling, drain active slots. On timeout ownership must remain intact. */
    @Override public void close()throws IOException{
        synchronized(this){
            closed=true;
            executor.shutdown();
        }
        try{
            if(!executor.awaitTermination(shutdownMillis,TimeUnit.MILLISECONDS))
                throw new IOException("Processing workers still active; shared resources must remain open");
        }catch(InterruptedException e){
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while draining processing workers",e);
        }
    }
}
