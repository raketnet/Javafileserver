package dk.dc.riddler.processing.process;

import java.io.*;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.*;

/** Internal transport for trusted, bounded Podman control commands. */
final class PodmanCommandRunner {
    private final Path directory;

    PodmanCommandRunner(Path directory){this.directory=directory;}

    Process start(List<String> command)throws IOException{return builder(command).start();}

    private ProcessBuilder builder(List<String> command){
        var builder=new ProcessBuilder(command).directory(directory.toFile())
                .redirectError(ProcessBuilder.Redirect.DISCARD);
        // Rootless Podman needs the dedicated account's HOME and runtime directory.
        var environment=builder.environment();
        environment.keySet().retainAll(Set.of("HOME","XDG_RUNTIME_DIR","PATH"));
        return builder;
    }

    String query(List<String> command,Duration budget)throws IOException{
        var process=builder(command).start();
        long deadline=System.nanoTime()+budget.toNanos();
        FutureTask<byte[]> output=new FutureTask<>(()->process.getInputStream().readNBytes(4097));
        Thread reader=Thread.startVirtualThread(output);
        try{
            process.getOutputStream().close();
            byte[] data=output.get(remaining(deadline).toNanos(),TimeUnit.NANOSECONDS);
            if(!process.waitFor(remaining(deadline).toNanos(),TimeUnit.NANOSECONDS))
                throw new IOException("Podman control deadline exceeded");
            if(process.exitValue()!=0)throw new IOException("Podman control command failed");
            if(data.length>4096)throw new IOException("Podman control response too large");
            return new String(data,java.nio.charset.StandardCharsets.UTF_8);
        }catch(InterruptedException e){
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("Podman control interrupted");
        }catch(ExecutionException|TimeoutException e){
            throw new IOException("Podman control response failed");
        }finally{
            if(process.isAlive())process.destroyForcibly();
            output.cancel(true);
            reader.interrupt();
        }
    }

    private static Duration remaining(long deadline)throws IOException{
        long nanos=deadline-System.nanoTime();
        if(nanos<=0)throw new IOException("Podman control deadline exceeded");
        return Duration.ofNanos(nanos);
    }
}
