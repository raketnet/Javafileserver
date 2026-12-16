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
    /** Validate settings without I/O or resource allocation; called for enabled providers at startup. */
    default void validateConfiguration(ProcessorConfiguration configuration) {
        java.util.Objects.requireNonNull(configuration,"configuration");
    }
    ContentProcessor open(ProcessorConfiguration configuration) throws IOException;
}
