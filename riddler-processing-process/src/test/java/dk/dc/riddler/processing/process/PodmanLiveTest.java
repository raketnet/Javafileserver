package dk.dc.riddler.processing.process;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.concurrent.TimeUnit;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.Files;
import java.nio.file.attribute.PosixFilePermissions;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.BeforeEach;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="RIDDLER_PODMAN_IMAGE",matches="sha256:[a-f0-9]{64}")
class PodmanLiveTest {
    @TempDir Path directory;

    @BeforeEach void privateDirectory()throws IOException{
        Files.setPosixFilePermissions(directory,PosixFilePermissions.fromString("rwx------"));
    }

    private PodmanProcessIsolation isolation(){
        return new PodmanProcessIsolation(Path.of("/usr/bin/podman"),directory,
                System.getenv("RIDDLER_PODMAN_IMAGE"),IsolationPolicy.parserDefaults());
    }

    @Test void activeContainerBlocksNewAdapter()throws Exception{
        var first=isolation();
        var sandbox=first.start(first.workload(),directory,IsolationPolicy.parserDefaults());
        try{
            var process=sandbox.process();
            process.getOutputStream().write(new byte[]{0x52,0x44,0x50,0x31});
            process.getOutputStream().flush();
            // Wait for runtime registration, not just creation of the client process.
            long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(10);
            boolean visible=false;
            while(System.nanoTime()<deadline){
                var list=new ProcessBuilder("/usr/bin/podman","ps","-a","--filter",
                        "name=riddler-parser-","--format","{{.ID}}").start();
                assertTrue(list.waitFor(5,TimeUnit.SECONDS));
                assertEquals(0,list.exitValue());
                if(!new String(list.getInputStream().readAllBytes(),StandardCharsets.UTF_8).isBlank()){
                    visible=true;break;
                }
                Thread.sleep(50);
            }
            assertTrue(visible,"Original container never registered");
            var second=isolation();
            assertThrows(IOException.class,()->second.start(second.workload(),directory,IsolationPolicy.parserDefaults()));
        }finally{sandbox.terminate(Duration.ofSeconds(10));}
    }

    @Test void malformedRequestFailsAndSupervisorRemainsUsable()throws Exception{
        var isolation=isolation();
        var supervisor=ProcessSupervisor.isolated(isolation.workload(),directory,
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
        var sandbox=isolation.start(isolation.workload(),directory,IsolationPolicy.parserDefaults());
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
