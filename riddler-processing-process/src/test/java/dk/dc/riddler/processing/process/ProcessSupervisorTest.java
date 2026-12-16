package dk.dc.riddler.processing.process;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class ProcessSupervisorTest {
    @TempDir Path directory;

    private ProcessSupervisor supervisor(String mode,Duration timeout,int limit){
        String executable=System.getProperty("os.name").startsWith("Windows")?"java.exe":"java";
        String java=Path.of(System.getProperty("java.home"),"bin",executable).toString();
        String classes=Path.of(System.getProperty("user.dir"),"target","test-classes").toAbsolutePath().toString();
        return new ProcessSupervisor(List.of(java,"-cp",classes,Child.class.getName(),mode),
                directory.toAbsolutePath(),timeout,65536,limit);
    }

    @Test void exchangesBytesAndCanBeReused()throws IOException{
        var supervisor=supervisor("echo",Duration.ofSeconds(10),65536);
        byte[] data=new byte[65536];
        data[0]=42;
        assertArrayEquals(data,supervisor.execute(data));
        assertArrayEquals(new byte[]{1,2},supervisor.execute(new byte[]{1,2}));
    }

    @Test void rejectsExcessOutputAndNonzeroExit(){
        assertThrows(IOException.class,()->supervisor("flood",Duration.ofSeconds(10),32).execute(new byte[0]));
        assertThrows(IOException.class,()->supervisor("fail",Duration.ofSeconds(10),32).execute(new byte[0]));
    }

    @Test void timesOutAndRejectsOversizeInput(){
        var supervisor=supervisor("sleep",Duration.ofMillis(300),32);
        assertTimeout(Duration.ofSeconds(8),()->assertThrows(IOException.class,()->supervisor.execute(new byte[0])));
        assertThrows(IOException.class,()->supervisor.execute(new byte[65537]));
    }

    public static class Child {
        public static void main(String[] args)throws Exception{
            switch(args[0]){
                case "echo" -> System.in.transferTo(System.out);
                case "flood" -> System.out.write(new byte[65536]);
                case "fail" -> System.exit(2);
                case "sleep" -> Thread.sleep(30000);
                default -> throw new IllegalArgumentException();
            }
        }
    }
}
