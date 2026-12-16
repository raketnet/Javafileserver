package dk.dc.riddler.processing.tika;

import dk.dc.riddler.spi.processing.ProcessorConfiguration;
import dk.dc.riddler.spi.processing.ProcessorRegistry;
import org.junit.jupiter.api.Test;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class TikaProcessorProviderTest {
    @Test void discoveryDoesNotEnableProcessing() {
        var registry=ProcessorRegistry.discover(getClass().getClassLoader(),Map.of());
        assertTrue(registry.discoveredIds().contains("tika"));
        assertTrue(registry.enabledIds().isEmpty());
        assertThrows(IllegalArgumentException.class,()->registry.open("tika","v1"));
    }

    @Test void requiresMatchingRevisionAndCreatesIndependentProcessors() throws Exception {
        var registry=ProcessorRegistry.discover(getClass().getClassLoader(),
                Map.of("tika",new ProcessorConfiguration("v1",Map.of())));
        assertThrows(IllegalArgumentException.class,()->registry.open("tika","v2"));
        try(var first=registry.open("tika","v1");var second=registry.open("tika","v1")){
            assertInstanceOf(TikaContentProcessor.class,first);
            assertInstanceOf(TikaContentProcessor.class,second);
            assertNotSame(first,second);
        }
    }

    @Test void rejectsUnsupportedConfigurationWithoutEchoingValues() {
        var registry=ProcessorRegistry.discover(getClass().getClassLoader(),
                Map.of("tika",new ProcessorConfiguration("v1",Map.of("UNKNOWN","sensitive-value"))));
        var error=assertThrows(IllegalArgumentException.class,()->registry.open("tika","v1"));
        assertFalse(error.getMessage().contains("sensitive-value"));
    }
}
