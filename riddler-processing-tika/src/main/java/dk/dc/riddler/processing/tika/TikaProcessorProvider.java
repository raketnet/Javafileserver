package dk.dc.riddler.processing.tika;

import dk.dc.riddler.core.processing.ContentProcessor;
import dk.dc.riddler.spi.processing.ProcessorConfiguration;
import dk.dc.riddler.spi.processing.ProcessorProvider;
import java.util.Objects;

/** Trusted factory for the fixed-budget MIME observation processor. */
public final class TikaProcessorProvider implements ProcessorProvider {
    @Override public String id() {
        return "tika";
    }

    @Override public void validateConfiguration(ProcessorConfiguration configuration) {
        Objects.requireNonNull(configuration,"configuration");
        if(!configuration.values().isEmpty())
            throw new IllegalArgumentException("Unsupported Tika processor configuration");
    }

    @Override public ContentProcessor open(ProcessorConfiguration configuration) {
        validateConfiguration(configuration);
        return new TikaContentProcessor();
    }
}
