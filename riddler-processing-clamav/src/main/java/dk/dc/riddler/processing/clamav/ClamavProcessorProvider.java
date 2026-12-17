package dk.dc.riddler.processing.clamav;

import dk.dc.riddler.core.processing.ContentProcessor;
import dk.dc.riddler.spi.processing.ProcessorConfiguration;
import dk.dc.riddler.spi.processing.ProcessorProvider;

public final class ClamavProcessorProvider implements ProcessorProvider {
    @Override public String id(){return "clamav";}
    @Override public void validateConfiguration(ProcessorConfiguration configuration){port(configuration);}
    @Override public ContentProcessor open(ProcessorConfiguration configuration){
        return new ClamavProcessor(port(configuration));
    }
    private static int port(ProcessorConfiguration configuration){
        if(!configuration.values().keySet().stream().allMatch("PORT"::equals))
            throw new IllegalArgumentException("Unsupported scanner configuration");
        try{
            int value=Integer.parseInt(configuration.values().getOrDefault("PORT","3310"));
            if(value<1||value>65535)throw new NumberFormatException();
            return value;
        }catch(NumberFormatException failure){throw new IllegalArgumentException("Invalid scanner port");}
    }
}
