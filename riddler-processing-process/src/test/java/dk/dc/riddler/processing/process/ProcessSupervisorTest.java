package dk.dc.riddler.processing.process;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.file.Files;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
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
                directory.toAbsolutePath(),timeout,mode.equals("blocked")?1024*1024:65536,limit);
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

    @Test void rejectsConcurrentCallAndTerminatesChildOnInterrupt()throws Exception{
        var supervisor=supervisor("signal",Duration.ofSeconds(30),32);
        var failure=new AtomicReference<Throwable>();
        var interrupted=new AtomicReference<Boolean>();
        Thread caller=Thread.ofPlatform().daemon().start(()->{
            try{supervisor.execute(new byte[0]);}
            catch(Throwable error){failure.set(error);}
            finally{interrupted.set(Thread.currentThread().isInterrupted());}
        });
        try{
            Path ready=directory.resolve("ready");
            long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(10);
            while(!Files.exists(ready)&&System.nanoTime()<deadline)Thread.sleep(20);
            assertTrue(Files.exists(ready),"Child did not signal startup");
            long pid=Long.parseLong(Files.readString(ready));
            var error=assertTimeout(Duration.ofSeconds(1),
                    ()->assertThrows(IOException.class,()->supervisor.execute(new byte[0])));
            assertEquals("Process supervisor already busy",error.getMessage());
            caller.interrupt();
            caller.join(8000);
            assertFalse(caller.isAlive());
            assertInstanceOf(InterruptedIOException.class,failure.get());
            assertEquals(Boolean.TRUE,interrupted.get());
            assertFalse(ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false));
        }finally{
            caller.interrupt();
            caller.join(8000);
        }
    }

    @Test void timesOutWhenChildDoesNotReadInput(){
        var supervisor=supervisor("blocked",Duration.ofMillis(500),32);
        assertTimeout(Duration.ofSeconds(8),()->assertThrows(IOException.class,
                ()->supervisor.execute(new byte[1024*1024])));
    }

    @Test void discardsStderrWithoutBlockingStdout()throws IOException{
        assertArrayEquals(new byte[]{42},supervisor("stderr",Duration.ofSeconds(10),32)
                .execute(new byte[0]));
    }

    public static class Child {
        public static void main(String[] args)throws Exception{
            switch(args[0]){
                case "echo" -> System.in.transferTo(System.out);
                case "flood" -> System.out.write(new byte[65536]);
                case "fail" -> System.exit(2);
                case "sleep", "blocked" -> Thread.sleep(30000);
                case "signal" -> {
                    Files.writeString(Path.of("ready.tmp"),Long.toString(ProcessHandle.current().pid()));
                    Files.move(Path.of("ready.tmp"),Path.of("ready"),java.nio.file.StandardCopyOption.ATOMIC_MOVE);
                    Thread.sleep(30000);
                }
                case "stderr" -> {
                    System.err.write(new byte[1024*1024]);
                    System.out.write(42);
                    System.out.flush();
                }
                default -> throw new IllegalArgumentException();
            }
        }
    }
}
