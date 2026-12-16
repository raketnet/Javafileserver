package dk.dc.riddler.core.processing;

import dk.dc.riddler.core.cas.TenantId;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Durable tenant-scoped job transitions. Repository uses its own authoritative
 * database clock. Every mutation is atomic; no transaction spans content I/O.
 * Creation and cancellation belong to the CAS publication/deletion transaction,
 * not this worker-facing port.
 */
public interface ProcessingJobRepository {
    /** Claim eligible jobs for exactly one configured processor revision.
     * Expired claims are eligible for recovery; exhausted attempts become FAILED.
     * Each successful claim increments attempts and uses a fresh fencing token.
     */
    List<ProcessingClaim> claim(TenantId tenant, String processorId, String revision,
                                int limit, int maxAttempts, Duration lease) throws IOException;

    /** Only a live, unexpired claim for a visible file may complete.
     * Result identity must match claim. False means claim no longer owns the job.
     */
    boolean complete(ProcessingClaim claim, ProcessingResult result) throws IOException;

    /** Retry with bounded delay, or fail terminally if attempts exhausted.
     * False means claim no longer owns the job.
     */
    boolean fail(ProcessingClaim claim, int maxAttempts, Duration retryDelay) throws IOException;

    /** Visible jobs only, bounded page in stable processor/revision order. */
    List<ProcessingJob> list(TenantId tenant, UUID fileId, int limit, int offset) throws IOException;

    /** Visible completed results only. */
    Optional<ProcessingResult> result(ProcessingJobId id) throws IOException;
}
