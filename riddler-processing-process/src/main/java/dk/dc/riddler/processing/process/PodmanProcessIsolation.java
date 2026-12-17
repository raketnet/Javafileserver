package dk.dc.riddler.processing.process;

import java.io.*;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.TimeUnit;

/**
 * Experimental rootless Podman adapter for a fixed, locally provisioned image.
 * Requires a dedicated trusted runtime account and qualified cgroup v2 host.
 * No document-controlled arguments, host mounts or unrestricted fallback.
 */
public final class PodmanProcessIsolation implements ProcessIsolation {
    private final Path executable, directory;
    private final String image;
    private final IsolationPolicy policy;
    private final PodmanCommandRunner runner;

    public PodmanProcessIsolation(Path executable,Path directory,String image,IsolationPolicy policy){
        this.executable=Objects.requireNonNull(executable);
        this.directory=Objects.requireNonNull(directory);
        this.image=Objects.requireNonNull(image);
        this.policy=Objects.requireNonNull(policy);
        this.runner=new PodmanCommandRunner(directory);
        if(!executable.isAbsolute()||!directory.isAbsolute()||!image.matches("sha256:[a-f0-9]{64}"))
            throw new IllegalArgumentException("Invalid fixed Podman configuration");
        if(!policy.equals(IsolationPolicy.parserDefaults()))
            throw new IllegalArgumentException("Only the parser qualification profile is supported");
    }

    /** Logical workload identifier used by ProcessSupervisor, not an arbitrary command. */
    public List<String> workload(){return List.of(executable.toString(),image);}

    List<String> createCommand(String name){
        if(!name.matches("riddler-parser-[a-f0-9]{32}"))
            throw new IllegalArgumentException("Invalid container identity");
        return List.of(executable.toString(),"create","--name",name,"--pull=never","-i",
                "--network=none","--read-only","--cap-drop=ALL","--security-opt=no-new-privileges",
                "--memory=256m","--memory-swap=256m","--cpus=1","--pids-limit=64",
                "--tmpfs","/tmp:rw,noexec,nosuid,nodev,size=32m","--user=10001:10001",
                "--log-driver=none","--timeout=30",image);
    }

    @Override public ProcessSandbox start(List<String> command,Path work,IsolationPolicy requested)throws IOException{
        if(!"Linux".equals(System.getProperty("os.name"))||!workload().equals(command)
                ||!directory.equals(work)||!policy.equals(requested))
            throw new IOException("Unapproved container workload");
        RuntimeLease lease=RuntimeLease.acquire(directory);
        try{
            return startOwned(lease);
        }catch(IOException|RuntimeException|Error failure){
            // Deliberately retain ownership on unverified startup: restart and
            // administrator inspection are required before reusing this runtime.
            failedLease=lease;
            throw failure;
        }
    }

    // Retains the channel for the lifetime of the fenced adapter.
    private RuntimeLease failedLease;
    private Sandbox activeSandbox;

    private ProcessSandbox startOwned(RuntimeLease lease)throws IOException{
        // Verify local runtime mode before accepting any document bytes.
        // This is a prerequisite check, not full effective-policy attestation.
        String mode=runner.query(List.of(executable.toString(),"info","--format",
                "{{.Host.Security.Rootless}} {{.Host.CgroupsVersion}}"),Duration.ofSeconds(5));
        if(!mode.strip().equals("true v2"))throw new IOException("Rootless cgroup v2 Podman required");
        String residual=runner.query(List.of(executable.toString(),"ps","--all","--filter",
                "name=^riddler-parser-","--format","{{.ID}}"),Duration.ofSeconds(5));
        if(!residual.isBlank())throw new IOException("Residual parser containers require administrator recovery");
        String name="riddler-parser-"+UUID.randomUUID().toString().replace("-","");
        try{
            String id=runner.query(createCommand(name),Duration.ofSeconds(10)).strip();
            if(!id.matches("[a-f0-9]{64}"))throw new IOException("Invalid created container ID");
            String registered=runner.query(List.of(executable.toString(),"inspect","--type","container",
                    "--format","{{.Id}} {{.State.Status}}",name),Duration.ofSeconds(5)).strip();
            if(!registered.equals(id+" created")&&!registered.equals(id+" configured"))
                throw new IOException("Container registration not verified");
            Process transport=runner.start(List.of(executable.toString(),"start","--attach","--interactive",id));
            activeSandbox=new Sandbox(name,transport,lease);
            return activeSandbox;
        }catch(IOException|RuntimeException|Error failure){
            // Cleanup by generated name even when create did not return an ID.
            boolean interrupted=Thread.interrupted();
            try{remove(name,System.nanoTime()+Duration.ofSeconds(10).toNanos());}
            catch(IOException|RuntimeException|Error cleanup){failure.addSuppressed(cleanup);}
            finally{if(interrupted)Thread.currentThread().interrupt();}
            throw failure;
        }
    }

    private final class Sandbox implements ProcessSandbox {
        private final String name;
        private final Process transport;
        private final RuntimeLease lease;
        private boolean removed;
        Sandbox(String name,Process transport,RuntimeLease lease){this.name=name;this.transport=transport;this.lease=lease;}
        public Process process(){return transport;}

        @Override public synchronized void terminate(Duration budget)throws IOException{
            if(removed)return;
            if(budget.isNegative()||budget.isZero())throw new IllegalArgumentException("Invalid cleanup budget");
            long deadline=System.nanoTime()+budget.toNanos();
            // Stop the attach client first to prevent it racing a subsequent removal.
            if(transport.isAlive())transport.destroyForcibly();
            try{
                if(!transport.waitFor(remaining(deadline).toNanos(),TimeUnit.NANOSECONDS))
                    throw new IOException("Podman transport still active");
            }catch(InterruptedException e){
                Thread.currentThread().interrupt();
                throw new InterruptedIOException("Container cleanup interrupted");
            }
            remove(name,deadline);
            lease.close();
            removed=true;
            activeSandbox=null;
        }
    }

    private void remove(String name,long deadline)throws IOException{
        runner.query(List.of(executable.toString(),"rm","--force","--ignore",name),remaining(deadline));
        String ids=runner.query(List.of(executable.toString(),"ps","--all","--filter","name=^"+name+"$",
                "--format","{{.ID}}"),remaining(deadline));
        if(!ids.isBlank())throw new IOException("Container removal not verified");
    }

    private static Duration remaining(long deadline)throws IOException{
        long nanos=deadline-System.nanoTime();
        if(nanos<=0)throw new IOException("Container cleanup deadline exceeded");
        return Duration.ofNanos(nanos);
    }
}
