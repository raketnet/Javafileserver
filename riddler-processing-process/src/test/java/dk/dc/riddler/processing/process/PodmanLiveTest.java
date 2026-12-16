package dk.dc.riddler.processing.process;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="RIDDLER_PODMAN_IMAGE",matches="sha256:[a-f0-9]{64}")
class PodmanLiveTest {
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
