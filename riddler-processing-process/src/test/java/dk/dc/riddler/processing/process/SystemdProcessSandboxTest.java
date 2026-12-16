package dk.dc.riddler.processing.process;

import java.io.*;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SystemdProcessSandboxTest {
    @Test void verifiesUnitEvenAfterTransportExitAndIsIdempotent()throws IOException{
        var calls=new AtomicInteger();
        var transport=new TestProcess(false);
        var sandbox=new SystemdProcessSandbox(transport,budget->calls.incrementAndGet());
        sandbox.terminate(Duration.ofSeconds(1));
        sandbox.terminate(Duration.ofSeconds(1));
        assertEquals(1,calls.get());
        assertSame(transport,sandbox.process());
    }

    @Test void retriesAfterUnverifiedCleanup()throws IOException{
        var calls=new AtomicInteger();
        var sandbox=new SystemdProcessSandbox(new TestProcess(false),budget->{
            if(calls.incrementAndGet()==1)throw new IOException("Unverified cleanup");
        });
        assertThrows(IOException.class,()->sandbox.terminate(Duration.ofSeconds(1)));
        sandbox.terminate(Duration.ofSeconds(1));
        assertEquals(2,calls.get());
    }

    @Test void terminatesRemainingTransport()throws IOException{
        var transport=new TestProcess(true);
        var sandbox=new SystemdProcessSandbox(transport,budget->{});
        sandbox.terminate(Duration.ofSeconds(1));
        assertFalse(transport.isAlive());
    }

    private static final class TestProcess extends Process {
        private boolean alive;
        TestProcess(boolean alive){this.alive=alive;}
        @Override public OutputStream getOutputStream(){return OutputStream.nullOutputStream();}
        @Override public InputStream getInputStream(){return InputStream.nullInputStream();}
        @Override public InputStream getErrorStream(){return InputStream.nullInputStream();}
        @Override public int waitFor(){return 0;}
        @Override public boolean waitFor(long timeout,TimeUnit unit){return !alive;}
        @Override public int exitValue(){
            if(alive)throw new IllegalThreadStateException();
            return 0;
        }
        @Override public void destroy(){alive=false;}
        @Override public Process destroyForcibly(){destroy();return this;}
        @Override public boolean isAlive(){return alive;}
    }
}
