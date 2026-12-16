package dk.dc.riddler.service.processing;

import dk.dc.riddler.core.processing.ContentProcessor;
import dk.dc.riddler.core.processing.ProcessingJobId;
import java.io.IOException;

/** Composition supplies an explicitly enabled, revision-bound processor. */
@FunctionalInterface
public interface ProcessorFactory {
    ContentProcessor open(ProcessingJobId id) throws IOException;
}
