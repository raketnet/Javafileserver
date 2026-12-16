package dk.dc.riddler.service.processing;

import dk.dc.riddler.core.processing.ProcessingJobId;
import dk.dc.riddler.service.DownloadHandle;
import java.io.IOException;

/** Trusted tenant-bound reader; returned handle owns a storage reader lease. */
@FunctionalInterface
public interface ProcessingContentReader {
    DownloadHandle open(ProcessingJobId id) throws IOException;
}
