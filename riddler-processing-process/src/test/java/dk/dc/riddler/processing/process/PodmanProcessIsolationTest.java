package dk.dc.riddler.processing.process;

import java.nio.file.Path;
import java.util.List;
import java.io.IOException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PodmanProcessIsolationTest {
    private final String image="sha256:"+"a".repeat(64);
    private final Path binary=Path.of("/usr/bin/podman"), directory=Path.of("/tmp");
    private final IsolationPolicy policy=IsolationPolicy.parserDefaults();

    @Test void fixedProfileAndImage(){
        var isolation=new PodmanProcessIsolation(binary,directory,image,policy);
        var command=isolation.createCommand("riddler-parser-"+"b".repeat(32));
        assertEquals(image,command.getLast());
        assertEquals("create",command.get(1));
        for(String flag:List.of("--network=none","--read-only","--cap-drop=ALL",
                "--security-opt=no-new-privileges","--memory=256m","--memory-swap=256m",
                "--cpus=1","--pids-limit=64","--timeout=30","--pull=never"))
            assertTrue(command.contains(flag),flag);
        assertThrows(IllegalArgumentException.class,()->isolation.createCommand("--privileged"));
        assertThrows(IOException.class,()->isolation.start(List.of("/bin/sh"),directory,policy));
    }

    @Test void rejectsMutableImageReference(){
        assertThrows(IllegalArgumentException.class,()->new PodmanProcessIsolation(
                binary,directory,"parser:latest",policy));
    }
}
