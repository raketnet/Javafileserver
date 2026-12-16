package dk.dc.riddler.spi.processing;

import dk.dc.riddler.core.processing.ContentProcessor;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ProcessorRegistryTest {
    private static final ProcessorConfiguration CONFIG=new ProcessorConfiguration("v1",Map.of("secret","hidden"));

    public static final class TestProvider implements ProcessorProvider {
        @Override public String id(){return "test-processor";}
        @Override public ContentProcessor open(ProcessorConfiguration configuration){
            return (job,file,content)->{throw new UnsupportedOperationException();};
        }
    }

    @Test void discoversWithoutEnabling(){
        var registry=ProcessorRegistry.discover(getClass().getClassLoader(),Map.of());
        assertTrue(registry.discoveredIds().contains("test-processor"));
        assertTrue(registry.enabledIds().isEmpty());
        assertThrows(IllegalArgumentException.class,()->registry.open("test-processor","v1"));
    }

    @Test void rejectsDuplicatesAndUnknownEnabledIds(){
        var provider=new TestProvider();
        assertThrows(IllegalArgumentException.class,()->new ProcessorRegistry(List.of(provider,provider),Map.of()));
        assertThrows(IllegalArgumentException.class,()->new ProcessorRegistry(List.of(provider),Map.of("unknown",CONFIG)));
    }

    @Test void validatesOnlyEnabledProvidersWithoutOpeningThem() {
        var validations=new AtomicInteger();
        var provider=new ProcessorProvider(){
            public String id(){return "validator";}
            public void validateConfiguration(ProcessorConfiguration config){
                validations.incrementAndGet();
                assertSame(CONFIG,config);
                throw new IllegalArgumentException("Invalid configuration");
            }
            public ContentProcessor open(ProcessorConfiguration config){
                throw new AssertionError("Startup must not allocate a processor");
            }
        };
        new ProcessorRegistry(List.of(provider),Map.of());
        assertEquals(0,validations.get());
        assertThrows(IllegalArgumentException.class,()->
                new ProcessorRegistry(List.of(provider),Map.of("validator",CONFIG)));
        assertEquals(1,validations.get());
    }

    @Test void onlyOpensExplicitlyEnabledRevisionAndCallerOwnsInstance() throws Exception {
        var opens=new AtomicInteger();
        var closes=new AtomicInteger();
        var provider=new ProcessorProvider(){
            public String id(){return "scanner";}
            public ContentProcessor open(ProcessorConfiguration config){
                assertSame(CONFIG,config);
                opens.incrementAndGet();
                return new ContentProcessor(){
                    public dk.dc.riddler.core.processing.ProcessingResult process(
                            dk.dc.riddler.core.processing.ProcessingJobId job,
                            dk.dc.riddler.core.FileRecord file,java.io.InputStream stream){
                        throw new UnsupportedOperationException();
                    }
                    public void close(){closes.incrementAndGet();}
                };
            }
        };
        var registry=new ProcessorRegistry(List.of(provider),Map.of("scanner",CONFIG));
        assertEquals(0,opens.get());
        assertEquals("v1",registry.revision("scanner"));
        assertThrows(IllegalArgumentException.class,()->registry.open("scanner","v2"));
        assertEquals(0,opens.get());
        try(var a=registry.open("scanner","v1");var b=registry.open("scanner","v1")){
            assertNotSame(a,b);
            assertEquals(2,opens.get());
        }
        assertEquals(2,closes.get());
        assertFalse(CONFIG.toString().contains("hidden"));
    }
}
