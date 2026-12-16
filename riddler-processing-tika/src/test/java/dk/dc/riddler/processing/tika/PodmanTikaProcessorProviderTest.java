package dk.dc.riddler.processing.tika;

import dk.dc.riddler.spi.processing.ProcessorConfiguration;
import dk.dc.riddler.spi.processing.ProcessorProvider;
import java.util.Map;
import java.util.ServiceLoader;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PodmanTikaProcessorProviderTest {
    @Test void discoversProviderAndValidatesWithoutLaunching()throws Exception{
        var provider=ServiceLoader.load(ProcessorProvider.class).stream()
                .map(ServiceLoader.Provider::get).filter(p->p.id().equals("tika-podman"))
                .findFirst().orElseThrow();
        var config=new ProcessorConfiguration("v1",Map.of("IMAGE_ID","sha256:"+"a".repeat(64),
                "WORK_DIRECTORY","/tmp"));
        provider.validateConfiguration(config);
        try(var processor=provider.open(config)){
            assertInstanceOf(IsolatedTikaProcessor.class,processor);
        }
    }

    @Test void rejectsMutableImageAndUnexpectedSettings(){
        var provider=new PodmanTikaProcessorProvider();
        assertThrows(IllegalArgumentException.class,()->provider.validateConfiguration(
                new ProcessorConfiguration("v1",Map.of("IMAGE_ID","parser:latest","WORK_DIRECTORY","/tmp"))));
        assertThrows(IllegalArgumentException.class,()->provider.validateConfiguration(
                new ProcessorConfiguration("v1",Map.of("IMAGE_ID","sha256:"+"a".repeat(64),
                        "WORK_DIRECTORY","/tmp","EXTRA","unexpected"))));
    }
}
