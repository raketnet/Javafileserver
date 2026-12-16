package dk.dc.riddler.processing.process;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

@EnabledOnOs(OS.LINUX)
class LinuxProcessIsolationTest {
    @TempDir Path directory;

    @Test void refusesUnapprovedWorkloadBeforeLaunch(){
        var attempts=new AtomicInteger();
        var command=List.of("/opt/riddler/java","-jar","/opt/riddler/parser.jar");
        var policy=IsolationPolicy.parserDefaults();
        var isolation=new LinuxProcessIsolation(command,directory,policy,p->{
            attempts.incrementAndGet();
            throw new IOException("Unavailable");
        });
        assertThrows(IOException.class,()->isolation.start(
                List.of("/bin/sh"),directory,policy));
        assertThrows(IOException.class,()->isolation.start(
                command,directory.resolve("other"),policy));
        assertThrows(IOException.class,()->isolation.start(
                command,directory,new IsolationPolicy(512L*1024*1024,100,64,Duration.ofSeconds(30))));
        assertEquals(0,attempts.get());
        assertThrows(IOException.class,()->isolation.start(command,directory,policy));
        assertEquals(1,attempts.get());
    }

    @Test void rejectsMissingSandbox(){
        var command=List.of("/opt/riddler/parser");
        var policy=IsolationPolicy.parserDefaults();
        var isolation=new LinuxProcessIsolation(command,directory,policy,p->null);
        assertThrows(IOException.class,()->isolation.start(command,directory,policy));
    }
}
