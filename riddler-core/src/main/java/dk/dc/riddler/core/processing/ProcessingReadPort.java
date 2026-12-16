package dk.dc.riddler.core.processing;

import dk.dc.riddler.core.cas.TenantId;
import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Read-only processing capability exposed by tenant-scoped storage. */
public interface ProcessingReadPort {
    List<ProcessingJob> listProcessing(TenantId tenant,UUID fileId,int limit,int offset)throws IOException;
    Optional<ProcessingResult> processingResult(ProcessingJobId id)throws IOException;
}
