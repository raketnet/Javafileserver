package dk.dc.riddler.processing.process;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * Experimental cgroup v2 cleanup verifier. The deployment-owned stop action
 * must authenticate and stop the exact unit, prevent new tasks from entering
 * it, and keep its cgroup available until verification completes.
 * A path alone is not proof of unit identity.
 */
final class CgroupUnitController implements SystemdProcessSandbox.UnitController {
    @FunctionalInterface
    interface StopAction {
        void stop(Duration budget)throws IOException;
    }

    private final Path events;
    private final StopAction stop;

    CgroupUnitController(Path events,StopAction stop){
        this.events=Objects.requireNonNull(events);
        this.stop=Objects.requireNonNull(stop);
        if(!events.isAbsolute()||!"cgroup.events".equals(events.getFileName().toString()))
            throw new IllegalArgumentException("Invalid cgroup event path");
    }

    @Override public void stopAndVerify(Duration budget)throws IOException{
        if(budget.isZero()||budget.isNegative()||budget.compareTo(Duration.ofMinutes(2))>0)
            throw new IllegalArgumentException("Invalid cleanup budget");
        long started=System.nanoTime();
        long nanos=budget.toNanos();
        stop.stop(budget);
        while(true){
            long remaining=nanos-(System.nanoTime()-started);
            if(remaining<=0)throw new IOException("Cgroup cleanup deadline exceeded");
            if(Thread.currentThread().isInterrupted())
                throw new InterruptedIOException("Cgroup cleanup interrupted");
            boolean active=populated(events);
            remaining=nanos-(System.nanoTime()-started);
            if(remaining<=0)throw new IOException("Cgroup cleanup deadline exceeded");
            if(!active)return;
            try{
                TimeUnit.NANOSECONDS.sleep(Math.min(remaining,TimeUnit.MILLISECONDS.toNanos(20)));
            }catch(InterruptedException failure){
                Thread.currentThread().interrupt();
                throw new InterruptedIOException("Cgroup cleanup interrupted");
            }
        }
    }

    static boolean populated(Path events)throws IOException{
        // cgroup.events is a small kernel-generated file. Reject oversized or
        // malformed reads; missing status is never interpreted as success.
        byte[] bytes;
        try(var in=Files.newInputStream(events)){
            bytes=in.readNBytes(4097);
        }
        if(bytes.length>4096)throw new IOException("Invalid cgroup status");
        String status=new String(bytes,java.nio.charset.StandardCharsets.US_ASCII);
        Boolean active=null;
        for(String line:status.split("\\R")){
            String[] fields=line.strip().split("\\s+");
            if(!fields[0].equals("populated"))continue;
            if(active!=null||fields.length!=2||(!fields[1].equals("0")&&!fields[1].equals("1")))
                throw new IOException("Invalid cgroup populated status");
            active=fields[1].equals("1");
        }
        if(active==null)throw new IOException("Missing cgroup populated status");
        return active;
    }
}
