package dk.dc.riddler.processing.process;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class ProcessIsolationTest {
    @TempDir Path directory;

    @Test void refusesExecutionWhenIsolationCannotBeEstablished(){
        var attempts=new AtomicInteger();
        ProcessIsolation unavailable=(command,work,policy)->{
            attempts.incrementAndGet();
            throw new IOException("Isolation unavailable");
        };
        var executable=Path.of(System.getProperty("java.home"),"bin","java").toAbsolutePath();
        var supervisor=ProcessSupervisor.isolated(List.of(executable.toString(),"-version"),
                directory,Duration.ofSeconds(30),1024,1024,unavailable,
                IsolationPolicy.parserDefaults());
        assertThrows(IOException.class,()->supervisor.execute(new byte[0]));
        assertThrows(IOException.class,()->supervisor.execute(new byte[0]));
        assertEquals(1,attempts.get());
    }

    @Test void validatesResourcePolicy(){
        assertThrows(IllegalArgumentException.class,()->new IsolationPolicy(
                0,100,64,Duration.ofSeconds(30)));
        assertThrows(IllegalArgumentException.class,()->new IsolationPolicy(
                256L*1024*1024,101,64,Duration.ofSeconds(30)));
        assertThrows(IllegalArgumentException.class,()->new IsolationPolicy(
                256L*1024*1024,100,0,Duration.ofSeconds(30)));
    }
}
