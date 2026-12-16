package dk.dc.riddler.core.processing;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Unique fencing token for one leased attempt. Repository enforces atomic ownership. */
public record ProcessingClaim(ProcessingJobId jobId, UUID attemptId, int attempt, Instant leaseUntil) {
    public ProcessingClaim {
        Objects.requireNonNull(jobId,"jobId");
        Objects.requireNonNull(attemptId,"attemptId");
        Objects.requireNonNull(leaseUntil,"leaseUntil");
        if(attempt<1) throw new IllegalArgumentException("Invalid attempt");
    }
}
