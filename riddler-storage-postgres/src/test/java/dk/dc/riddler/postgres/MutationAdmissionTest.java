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

    @Test void validatesBounds() {
        assertThrows(IllegalArgumentException.class,
                () -> new MutationAdmission(0, 0, Duration.ZERO));
        assertThrows(IllegalArgumentException.class,
                () -> new MutationAdmission(1, -1, Duration.ZERO));
        assertThrows(IllegalArgumentException.class,
                () -> new MutationAdmission(1, 0, Duration.ofSeconds(-1)));
    }
}
