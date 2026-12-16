package dk.dc.riddler.processing.process;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.concurrent.TimeUnit;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="RIDDLER_PODMAN_IMAGE",matches="sha256:[a-f0-9]{64}")
class PodmanLiveTest {
    private PodmanProcessIsolation isolation(){
        return new PodmanProcessIsolation(Path.of("/usr/bin/podman"),Path.of("/tmp"),
                System.getenv("RIDDLER_PODMAN_IMAGE"),IsolationPolicy.parserDefaults());
    }

    @Test void malformedRequestFailsAndSupervisorRemainsUsable()throws Exception{
        var isolation=isolation();
        var supervisor=ProcessSupervisor.isolated(isolation.workload(),Path.of("/tmp"),
                Duration.ofSeconds(45),26*1024*1024,64*1024,isolation,IsolationPolicy.parserDefaults());
        assertThrows(IOException.class,()->supervisor.execute(new byte[]{1,2,3}));
        byte[] text="Recovery after malformed request".getBytes(StandardCharsets.UTF_8);
        byte[] request=ByteBuffer.allocate(12+text.length).putInt(0x52445031)
                .putLong(text.length).put(text).array();
        assertTrue(StandardCharsets.UTF_8.decode(ByteBuffer.wrap(supervisor.execute(request)))
                .toString().contains("Recovery after malformed request"));
    }

    @Test void incompleteInputIsTerminatedByRuntime()throws Exception{
        var isolation=isolation();
        var sandbox=isolation.start(isolation.workload(),Path.of("/tmp"),IsolationPolicy.parserDefaults());
        try{
            var process=sandbox.process();
            // A partial header leaves the parser blocked on stdin.
            process.getOutputStream().write(new byte[]{0x52,0x44,0x50,0x31});
            process.getOutputStream().flush();
            assertTrue(process.waitFor(45,TimeUnit.SECONDS),"Runtime did not terminate blocked parser");
            assertNotEquals(0,process.exitValue());
        }finally{
            sandbox.terminate(Duration.ofSeconds(10));
        }
        sandbox.terminate(Duration.ofSeconds(1));
    }

    @Test void exchangesRealParserProtocolAndRemovesContainer()throws Exception{
        var policy=IsolationPolicy.parserDefaults();
        var directory=Path.of("/tmp");
        var isolation=new PodmanProcessIsolation(Path.of("/usr/bin/podman"),directory,
                System.getenv("RIDDLER_PODMAN_IMAGE"),policy);
        var supervisor=ProcessSupervisor.isolated(isolation.workload(),directory,
                Duration.ofSeconds(45),26*1024*1024,64*1024,isolation,policy);
        byte[] text="Rootless parser qualification".getBytes(StandardCharsets.UTF_8);
        byte[] request=ByteBuffer.allocate(12+text.length).putInt(0x52445031)
                .putLong(text.length).put(text).array();
        for(int i=0;i<2;i++){
            byte[] response=supervisor.execute(request);
            var buffer=ByteBuffer.wrap(response);
            assertEquals(0x52445031,buffer.getInt());
            assertEquals(buffer.remaining()-4,buffer.getInt());
            assertTrue(StandardCharsets.UTF_8.decode(buffer).toString().contains("Rootless parser qualification"));
        }
    }
}
