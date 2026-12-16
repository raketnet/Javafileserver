package dk.dc.riddler.spi.processing;

import dk.dc.riddler.core.processing.ContentProcessor;
import java.io.IOException;

/**
 * Trusted startup-discovered factory. Discovery must not allocate resources.
 * Each successful open returns an independently owned processor instance.
 * The caller must not share an instance concurrently unless its contract permits it.
 */
public interface ProcessorProvider {
    String id();
    ContentProcessor open(ProcessorConfiguration configuration) throws IOException;
}
