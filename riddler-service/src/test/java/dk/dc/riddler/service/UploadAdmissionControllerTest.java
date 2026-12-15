package dk.dc.riddler.service;

import org.junit.jupiter.api.Test;
import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

class UploadAdmissionControllerTest {
    @Test void concurrentAndByteLimitsAreIndependent() throws Exception {
        var count=new UploadAdmissionController(1,100,10);
        try(var permit=count.acquire()) {
            assertThrows(IOException.class,count::acquire);
            assertEquals(10,count.snapshot().reservedBytes());
        }
        var bytes=new UploadAdmissionController(4,25,10);
        try(var first=bytes.acquire(); var second=bytes.acquire()) {
            assertThrows(IOException.class,bytes::acquire);
            assertEquals(2,bytes.snapshot().active());
            first.close();
            first.close();
            try(var third=bytes.acquire()) {
                assertEquals(20,bytes.snapshot().reservedBytes());
            }
        }
        assertEquals(0,bytes.snapshot().reservedBytes());
    }

    @Test void concurrentAcquisitionCannotOversubscribe() throws Exception {
        var admission=new UploadAdmissionController(4,30,10);
        var ready=new CountDownLatch(8);
        var release=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(8)) {
            var results=new java.util.ArrayList<Future<Boolean>>();
            try {
                for(int i=0;i<8;i++) results.add(pool.submit(()-> {
                    UploadAdmissionController.Permit permit;
                    try { permit=admission.acquire(); }
                    catch(IOException rejected) { ready.countDown(); return false; }
                    try(permit) {
                        ready.countDown();
                        if(!release.await(10,TimeUnit.SECONDS)) throw new AssertionError("Release timed out");
                        return true;
                    }
                }));
                assertTrue(ready.await(5,TimeUnit.SECONDS));
                assertEquals(3,admission.snapshot().active());
                assertEquals(30,admission.snapshot().reservedBytes());
            } finally { release.countDown(); }
            int successes=0;
            for(var result:results) if(result.get(10,TimeUnit.SECONDS)) successes++;
            assertEquals(3,successes);
            assertEquals(0,admission.snapshot().active());
        }
    }

    @Test void shutdownRejectsNewWorkAndDrainsExistingPermits() throws Exception {
        var admission=new UploadAdmissionController(2,20,10);
        var permit=admission.acquire();
        admission.stopAdmission();
        assertThrows(IOException.class,admission::acquire);
        assertFalse(admission.awaitDrained(Duration.ZERO));
        try(var pool=Executors.newSingleThreadExecutor()) {
            var drain=pool.submit(()->admission.awaitDrained(Duration.ofSeconds(5)));
            permit.close();
            assertTrue(drain.get(10,TimeUnit.SECONDS));
        }
        assertFalse(admission.snapshot().accepting());
        assertThrows(IOException.class,admission::acquire);
    }

    @Test void interruptedDrainDoesNotReleasePermits() throws Exception {
        var admission=new UploadAdmissionController(1,10,10);
        try(var permit=admission.acquire()) {
            admission.stopAdmission();
            Thread.currentThread().interrupt();
            try {
                assertThrows(InterruptedException.class,()->admission.awaitDrained(Duration.ofSeconds(1)));
                assertEquals(1,admission.snapshot().active());
            } finally { Thread.interrupted(); }
        }
        assertTrue(admission.awaitDrained(Duration.ZERO));
    }

    @Test void invalidLimitsRejected() {
        assertThrows(IllegalArgumentException.class,()->new UploadAdmissionController(0,10,10));
        assertThrows(IllegalArgumentException.class,()->new UploadAdmissionController(1,9,10));
        assertThrows(IllegalArgumentException.class,()->new UploadAdmissionController(1,10,0));
    }
}
