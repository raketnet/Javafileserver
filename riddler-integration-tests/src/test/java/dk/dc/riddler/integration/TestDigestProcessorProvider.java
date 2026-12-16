package dk.dc.riddler.integration;

import dk.dc.riddler.core.processing.*;
import dk.dc.riddler.spi.processing.*;
import java.time.Instant;
import java.util.Map;

/** Test-only provider; never included in the executable server. */
public final class TestDigestProcessorProvider implements ProcessorProvider {
    public String id(){return "test-count";}
    public ContentProcessor open(ProcessorConfiguration config){
        String label=config.require("LABEL");
        return (job,file,input)->{
            long count=input.transferTo(java.io.OutputStream.nullOutputStream());
            return new ProcessingResult(job,"test-1",Instant.now(),
                    ProcessingResult.Verdict.NOT_APPLICABLE,
                    Map.of("bytes",Long.toString(count),"label",label));
        };
    }
}
