package dk.dc.riddler.processing.process;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import static org.junit.jupiter.api.Assertions.*;

@EnabledOnOs(OS.LINUX)
class PodmanCommandRunnerTest {
    private final PodmanCommandRunner runner=new PodmanCommandRunner(Path.of("/tmp"));

    @Test void boundedControlResponse()throws Exception{
        assertEquals("ok",runner.query(List.of("/usr/bin/printf","ok"),Duration.ofSeconds(2)));
        assertThrows(IOException.class,()->runner.query(
                List.of("/usr/bin/printf","%05000d","0"),Duration.ofSeconds(2)));
    }

    @Test void rejectsFailureAndTimeout(){
        assertThrows(IOException.class,()->runner.query(List.of("/usr/bin/false"),Duration.ofSeconds(2)));
        assertThrows(IOException.class,()->runner.query(List.of("/usr/bin/sleep","10"),Duration.ofMillis(100)));
    }
}
