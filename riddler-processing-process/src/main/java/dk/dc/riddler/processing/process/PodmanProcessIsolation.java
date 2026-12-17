package dk.dc.riddler.processing.process;

import java.io.*;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;

/**
 * Experimental rootless Podman adapter for a fixed, locally provisioned image.
 * Requires a dedicated trusted runtime account and qualified cgroup v2 host.
 * No document-controlled arguments, host mounts or unrestricted fallback.
 */
public final class PodmanProcessIsolation implements ProcessIsolation {
    private final Path executable, directory;
    private final String image;
    private final IsolationPolicy policy;

    public PodmanProcessIsolation(Path executable,Path directory,String image,IsolationPolicy policy){
        this.executable=Objects.requireNonNull(executable);
        this.directory=Objects.requireNonNull(directory);
        this.image=Objects.requireNonNull(image);
        this.policy=Objects.requireNonNull(policy);
        if(!executable.isAbsolute()||!directory.isAbsolute()||!image.matches("sha256:[a-f0-9]{64}"))
            throw new IllegalArgumentException("Invalid fixed Podman configuration");
        if(!policy.equals(IsolationPolicy.parserDefaults()))
            throw new IllegalArgumentException("Only the parser qualification profile is supported");
    }

    /** Logical workload identifier used by ProcessSupervisor, not an arbitrary command. */
    public List<String> workload(){return List.of(executable.toString(),image);}

    List<String> runCommand(String name){
        if(!name.matches("riddler-parser-[a-f0-9]{32}"))
            throw new IllegalArgumentException("Invalid container identity");
        return List.of(executable.toString(),"run","--name",name,"--pull=never","-i",
                "--network=none","--read-only","--cap-drop=ALL","--security-opt=no-new-privileges",
                "--memory=256m","--memory-swap=256m","--cpus=1","--pids-limit=64",
                "--tmpfs","/tmp:rw,noexec,nosuid,nodev,size=32m","--user=10001:10001",
                "--log-driver=none","--timeout=30",image);
    }

    @Override public ProcessSandbox start(List<String> command,Path work,IsolationPolicy requested)throws IOException{
        if(!"Linux".equals(System.getProperty("os.name"))||!workload().equals(command)
                ||!directory.equals(work)||!policy.equals(requested))
            throw new IOException("Unapproved container workload");
        // Verify local runtime mode before accepting any document bytes.
        // This is a prerequisite check, not full effective-policy attestation.
        String mode=query(List.of(executable.toString(),"info","--format",
                "{{.Host.Security.Rootless}} {{.Host.CgroupsVersion}}"),Duration.ofSeconds(5));
        if(!mode.strip().equals("true v2"))throw new IOException("Rootless cgroup v2 Podman required");
        String residual=query(List.of(executable.toString(),"ps","--all","--filter",
                "name=^riddler-parser-","--format","{{.ID}}"),Duration.ofSeconds(5));
        if(!residual.isBlank())throw new IOException("Residual parser containers require administrator recovery");
        String name="riddler-parser-"+UUID.randomUUID().toString().replace("-","");
        Process transport=builder(runCommand(name)).start();
        return new Sandbox(name,transport);
    }

    private ProcessBuilder builder(List<String> command){
        var builder=new ProcessBuilder(command).directory(directory.toFile())
                .redirectError(ProcessBuilder.Redirect.DISCARD);
        // Rootless Podman needs the dedicated account's HOME and runtime directory.
        var environment=builder.environment();
        environment.keySet().retainAll(Set.of("HOME","XDG_RUNTIME_DIR","PATH"));
        return builder;
    }

    private String query(List<String> command,Duration budget)throws IOException{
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

    private final class Sandbox implements ProcessSandbox {
        private final String name;
        private final Process transport;
        private boolean removed;
        Sandbox(String name,Process transport){this.name=name;this.transport=transport;}
        public Process process(){return transport;}

        @Override public synchronized void terminate(Duration budget)throws IOException{
            if(removed)return;
            if(budget.isNegative()||budget.isZero())throw new IllegalArgumentException("Invalid cleanup budget");
            long deadline=System.nanoTime()+budget.toNanos();
            // Stop the run client first to prevent it racing a subsequent removal.
            if(transport.isAlive())transport.destroyForcibly();
            try{
                if(!transport.waitFor(remaining(deadline).toNanos(),TimeUnit.NANOSECONDS))
                    throw new IOException("Podman transport still active");
            }catch(InterruptedException e){
                Thread.currentThread().interrupt();
                throw new InterruptedIOException("Container cleanup interrupted");
            }
            query(List.of(executable.toString(),"rm","--force","--ignore",name),remaining(deadline));
            // Verify absence in the same local runtime namespace.
            String ids=query(List.of(executable.toString(),"ps","--all","--filter","name=^"+name+"$",
                    "--format","{{.ID}}"),remaining(deadline));
            if(!ids.isBlank())throw new IOException("Container removal not verified");
            removed=true;
        }
    }

    private static Duration remaining(long deadline)throws IOException{
        long nanos=deadline-System.nanoTime();
        if(nanos<=0)throw new IOException("Container cleanup deadline exceeded");
        return Duration.ofNanos(nanos);
    }
}
