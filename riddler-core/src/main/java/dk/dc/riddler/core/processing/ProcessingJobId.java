package dk.dc.riddler.core.processing;

import dk.dc.riddler.core.cas.TenantId;
import java.util.Objects;
import java.util.UUID;

/** Logical-file identity; configuration revision includes processing policy. */
public record ProcessingJobId(TenantId tenant, UUID fileId, String processorId, String revision) {
    public ProcessingJobId {
        Objects.requireNonNull(tenant,"tenant");
        Objects.requireNonNull(fileId,"fileId");
        if(processorId==null || !processorId.matches("[a-z][a-z0-9-]{0,63}"))
            throw new IllegalArgumentException("Invalid processor ID");
        if(revision==null || !revision.matches("[A-Za-z0-9._-]{1,128}"))
            throw new IllegalArgumentException("Invalid processing revision");
    }
}
