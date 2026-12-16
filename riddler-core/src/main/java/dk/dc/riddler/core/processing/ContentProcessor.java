package dk.dc.riddler.core.processing;

import dk.dc.riddler.core.FileRecord;
import java.io.IOException;
import java.io.InputStream;

/**
 * Trusted processor implementation. Input belongs to caller; do not close or retain it.
 * Return only bounded observations for the supplied job. CLEAN requires successful
 * scanning of complete input; failures must throw or return INCONCLUSIVE.
 * The orchestration layer validates result identity and controls persistence.
 */
public interface ContentProcessor extends AutoCloseable {
    ProcessingResult process(ProcessingJobId jobId, FileRecord file, InputStream content) throws IOException;
    @Override default void close() throws IOException {}
}
