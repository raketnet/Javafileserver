package dk.dc.riddler.core.processing;

import java.time.Instant;
import java.util.Objects;

/** Immutable catalog snapshot. State transitions belong to the durable repository. */
public record ProcessingJob(ProcessingJobId id, ProcessingStatus status, int attempts,
                            Instant createdAt, Instant updatedAt, Instant nextAttemptAt,
                            ProcessingClaim claim) {
    public ProcessingJob {
        Objects.requireNonNull(id,"id");
        Objects.requireNonNull(status,"status");
        Objects.requireNonNull(createdAt,"createdAt");
        Objects.requireNonNull(updatedAt,"updatedAt");
        if(attempts<0 || updatedAt.isBefore(createdAt))
            throw new IllegalArgumentException("Invalid job history");
        if(status==ProcessingStatus.RUNNING) {
            if(claim==null || !id.equals(claim.jobId()) || attempts!=claim.attempt()
                    || !claim.leaseUntil().isAfter(updatedAt))
                throw new IllegalArgumentException("Invalid running claim");
        } else if(claim!=null) {
            throw new IllegalArgumentException("Unexpected claim");
        }
        boolean scheduled=status==ProcessingStatus.PENDING || status==ProcessingStatus.RETRY;
        if(scheduled!=(nextAttemptAt!=null) || scheduled && nextAttemptAt.isBefore(createdAt))
            throw new IllegalArgumentException("Invalid schedule");
        if(status==ProcessingStatus.PENDING && attempts!=0
                || (status==ProcessingStatus.RETRY || status==ProcessingStatus.COMPLETED
                    || status==ProcessingStatus.FAILED) && attempts==0)
            throw new IllegalArgumentException("Invalid attempt history");
    }

    public static ProcessingJob pending(ProcessingJobId id,Instant now) {
        return new ProcessingJob(id,ProcessingStatus.PENDING,0,now,now,now,null);
    }
}
