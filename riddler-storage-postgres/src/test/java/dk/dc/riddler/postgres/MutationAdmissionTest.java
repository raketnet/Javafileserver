package dk.dc.riddler.postgres;

import java.time.Duration;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MutationAdmissionTest {
    @Test void boundedCapacityAndIdempotentRelease() throws Exception {
        var gate = new MutationAdmission(1, 0, Duration.ZERO);
        var permit = gate.acquire().orElseThrow();
        assertTrue(gate.acquire().isEmpty());
        permit.close();
        permit.close();
        try (var next = gate.acquire().orElseThrow()) {
            assertTrue(gate.acquire().isEmpty());
        }
    }

    @Test void timeoutReturnsQueueSlot() throws Exception {
        var gate = new MutationAdmission(1, 1, Duration.ofMillis(20));
        try (var held = gate.acquire().orElseThrow()) {
            assertTrue(gate.acquire().isEmpty());
            assertTrue(gate.acquire().isEmpty());
        }
        try (var next = gate.acquire().orElseThrow()) {
            assertNotNull(next);
        }
    }

    @Test void interruptionDoesNotLeakCapacity() throws Exception {
        var gate = new MutationAdmission(1, 1, Duration.ofSeconds(5));
        try (var held = gate.acquire().orElseThrow()) {
            var started = new CountDownLatch(1);
            var done = new CompletableFuture<Boolean>();
            var thread = new Thread(() -> {
                started.countDown();
                try (var permit = gate.acquire().orElseThrow()) {
                    done.complete(false);
                } catch (InterruptedException expected) {
                    done.complete(true);
                } catch (Throwable failure) {
                    done.completeExceptionally(failure);
                }
            });
            thread.start();
            try {
                assertTrue(started.await(2, TimeUnit.SECONDS));
                thread.interrupt();
                assertTrue(done.get(2, TimeUnit.SECONDS));
            } finally {
                thread.interrupt();
                thread.join(2000);
            }
        }
        try (var next = gate.acquire().orElseThrow()) {
            assertNotNull(next);
        }
    }

    @Test void saturatedQueueRejectsWithoutLosingPermit() throws Exception {
        var gate = new MutationAdmission(1, 1, Duration.ofSeconds(2));
        var held = gate.acquire().orElseThrow();
        var started = new CountDownLatch(1);
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var finished = new CompletableFuture<Void>();
        var waiter = new Thread(() -> {
            started.countDown();
            try (var permit = gate.acquire().orElseThrow()) {
                entered.countDown();
                if (!release.await(3, TimeUnit.SECONDS))
                    throw new AssertionError("Release timeout");
                finished.complete(null);
            } catch (Throwable failure) {
                finished.completeExceptionally(failure);
            }
        });
        waiter.start();
        try {
            assertTrue(started.await(1, TimeUnit.SECONDS));
            // Wait until the sole queue slot is occupied. No timing-based sleep.
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(1);
            while (waiter.getState() != Thread.State.TIMED_WAITING
                    && System.nanoTime() < deadline) Thread.onSpinWait();
            assertEquals(Thread.State.TIMED_WAITING, waiter.getState());
            assertTrue(gate.acquire().isEmpty());
            held.close();
            assertTrue(entered.await(1, TimeUnit.SECONDS));
            release.countDown();
            finished.get(2, TimeUnit.SECONDS);
        } finally {
            held.close();
            release.countDown();
            waiter.interrupt();
            waiter.join(3000);
        }
        try (var next = gate.acquire().orElseThrow()) {
            assertNotNull(next);
        }
    }

    @Test void validatesBounds() {
        assertThrows(IllegalArgumentException.class,
                () -> new MutationAdmission(0, 0, Duration.ZERO));
        assertThrows(IllegalArgumentException.class,
                () -> new MutationAdmission(1, -1, Duration.ZERO));
        assertThrows(IllegalArgumentException.class,
                () -> new MutationAdmission(1, 0, Duration.ofSeconds(-1)));
    }
}
