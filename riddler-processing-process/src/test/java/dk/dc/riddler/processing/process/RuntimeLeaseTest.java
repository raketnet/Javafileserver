package dk.dc.riddler.processing.process;

import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import static org.junit.jupiter.api.Assertions.*;

@EnabledOnOs(OS.LINUX)
class RuntimeLeaseTest {
    @TempDir Path directory;

    @Test void excludesSeparateJvmAndReleasesOnExit()throws Exception{
        String java=Path.of(System.getProperty("java.home"),"bin","java").toString();
        String classpath=System.getProperty("surefire.test.class.path",System.getProperty("java.class.path"));
        try(var first=RuntimeLease.acquire(directory)){
            var child=new ProcessBuilder(java,"-cp",classpath,Probe.class.getName(),directory.toString())
                    .redirectErrorStream(true).start();
            try{
                assertTrue(child.waitFor(10,TimeUnit.SECONDS));
                assertEquals(2,child.exitValue(),new String(child.getInputStream().readAllBytes()));
            }finally{if(child.isAlive())child.destroyForcibly();}
        }
        var child=new ProcessBuilder(java,"-cp",classpath,Probe.class.getName(),directory.toString())
                .redirectErrorStream(true).start();
        try{
            assertTrue(child.waitFor(10,TimeUnit.SECONDS));
            assertEquals(0,child.exitValue(),new String(child.getInputStream().readAllBytes()));
        }finally{if(child.isAlive())child.destroyForcibly();}
        try(var next=RuntimeLease.acquire(directory)){assertNotNull(next);}
    }

    public static class Probe {
        public static void main(String[] args)throws Exception{
            try(var lease=RuntimeLease.acquire(Path.of(args[0]))){
                System.out.println("acquired");
            }catch(IOException e){
                System.err.println(e.getMessage());
                System.exit(2);
            }
        }
    }

    @Test void exclusiveUntilReleased()throws Exception{
        try(var first=RuntimeLease.acquire(directory)){
            assertThrows(IOException.class,()->RuntimeLease.acquire(directory));
        }
        try(var next=RuntimeLease.acquire(directory)){
            assertNotNull(next);
        }
    }
}
