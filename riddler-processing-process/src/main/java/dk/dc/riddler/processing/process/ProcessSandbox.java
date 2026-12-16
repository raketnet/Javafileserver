package dk.dc.riddler.processing.process;

import java.io.IOException;
import java.time.Duration;

/**
 * Owns one contained execution, including the entire descendant group.
 * The process handle is used for protocol I/O, not as proof of containment.
 */
public interface ProcessSandbox {
    Process process();

    /**
     * Terminate all workload tasks and release isolation resources, even when
     * the leader has already exited. Return only after verified cleanup.
     * Implementations must be idempotent and respect the cleanup budget.
     * Unverified cleanup must be reported as failure.
     */
    void terminate(Duration budget)throws IOException;
}
