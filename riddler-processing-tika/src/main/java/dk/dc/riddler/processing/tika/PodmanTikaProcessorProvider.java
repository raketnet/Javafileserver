package dk.dc.riddler.processing.tika;

import dk.dc.riddler.core.processing.ContentProcessor;
import dk.dc.riddler.processing.process.*;
import dk.dc.riddler.spi.processing.ProcessorConfiguration;
import dk.dc.riddler.spi.processing.ProcessorProvider;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Set;

/** Experimental opt-in provider. Not packaged in the production server. */
public final class PodmanTikaProcessorProvider implements ProcessorProvider {
    private static final ParserCapacity CAPACITY=new ParserCapacity(1);

    @Override public String id(){return "tika-podman";}

    @Override public void validateConfiguration(ProcessorConfiguration configuration){
        isolation(configuration);
    }

    private static PodmanProcessIsolation isolation(ProcessorConfiguration configuration){
        if(!configuration.values().keySet().equals(Set.of("IMAGE_ID","WORK_DIRECTORY")))
            throw new IllegalArgumentException("Expected IMAGE_ID and WORK_DIRECTORY");
        return new PodmanProcessIsolation(Path.of("/usr/bin/podman"),
                Path.of(configuration.require("WORK_DIRECTORY")),
                configuration.require("IMAGE_ID"),IsolationPolicy.parserDefaults());
    }

    @Override public ContentProcessor open(ProcessorConfiguration configuration){
        var isolation=isolation(configuration);
        var supervisor=ProcessSupervisor.isolated(isolation.workload(),
                Path.of(configuration.require("WORK_DIRECTORY")),Duration.ofSeconds(45),
                26*1024*1024,64*1024,isolation,IsolationPolicy.parserDefaults());
        return new IsolatedTikaProcessor(supervisor,CAPACITY);
    }
}
