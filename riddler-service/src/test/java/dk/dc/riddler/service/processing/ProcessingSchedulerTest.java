package dk.dc.riddler.service.processing;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ProcessingSchedulerTest {
    @Test void boundedSlotsDrainAndShutdownCanBeRetried()throws Exception{
        var entered=new CountDownLatch(2);
        var release=new CountDownLatch(1);
        var calls=new AtomicInteger();
        ProcessingScheduler.Slot slot=()->{
            calls.incrementAndGet();
            entered.countDown();
            try{if(!release.await(10,TimeUnit.SECONDS))throw new IOException("Test timed out");}
            catch(InterruptedException e){Thread.currentThread().interrupt();throw new IOException(e);}
            return true;
        };
        var scheduler=ProcessingScheduler.forTest(List.of(slot,slot),Duration.ofMillis(10),Duration.ofMillis(100));
        try{
            scheduler.start();scheduler.start();
            assertTrue(entered.await(5,TimeUnit.SECONDS));
            assertEquals(2,calls.get());
            assertThrows(IOException.class,scheduler::close);
            assertThrows(IllegalStateException.class,scheduler::start);
        }finally{
            release.countDown();
            // The test uses a bounded wait; repeated close is supported.
            long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
            for(;;){
                try{scheduler.close();break;}
                catch(IOException e){if(System.nanoTime()>=deadline)throw e;}
            }
        }
        assertEquals(2,calls.get());
    }

    @Test void throwingTelemetryDoesNotPreventRecoveryOrShutdown()throws Exception{
        var calls=new AtomicInteger();
        var recovered=new CountDownLatch(1);
        try(var scheduler=ProcessingScheduler.forTest(List.of(()->{
            if(calls.incrementAndGet()==1)throw new IOException("Transient");
            recovered.countDown();return false;
        }),Duration.ofMillis(10),Duration.ofSeconds(2))){
            scheduler.start((outcome,nanos)->{throw new IllegalStateException("Metrics unavailable");});
            assertTrue(recovered.await(5,TimeUnit.SECONDS));
        }
    }

    @Test void transientFailureDoesNotStopPolling()throws Exception{
        var calls=new AtomicInteger();
        var recovered=new CountDownLatch(1);
        try(var scheduler=ProcessingScheduler.forTest(List.of(()->{
            if(calls.incrementAndGet()==1)throw new IOException("Transient");
            recovered.countDown();return false;
        }),Duration.ofMillis(10),Duration.ofSeconds(2))){
            scheduler.start();
            assertTrue(recovered.await(5,TimeUnit.SECONDS));
        }
    }
}
