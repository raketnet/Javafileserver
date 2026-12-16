package dk.dc.riddler.processing.process;

import java.io.*;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Experimental single-slot supervisor for a trusted executable.
 * Not an OS sandbox. Accepts already bounded input to avoid retaining a
 * caller-owned blocking stream after cancellation.
 */
public final class ProcessSupervisor {
    private static final int MAX_INPUT=26*1024*1024;
    private static final int MAX_OUTPUT=64*1024;
    private final List<String> command;
    private final Path directory;
    private final long timeoutNanos;
    private final int inputLimit,outputLimit;
    private final ReentrantLock slot=new ReentrantLock();
    private volatile boolean unusable;
    private final ProcessIsolation isolation;
    private final IsolationPolicy policy;

    public ProcessSupervisor(List<String> command,Path directory,Duration timeout,
                             int inputLimit,int outputLimit){
        this(command,directory,timeout,inputLimit,outputLimit,null,null);
    }

    /** Explicit isolated execution path; no unrestricted fallback on failure. */
    public static ProcessSupervisor isolated(List<String> command,Path directory,
            Duration timeout,int inputLimit,int outputLimit,
            ProcessIsolation isolation,IsolationPolicy policy){
        java.util.Objects.requireNonNull(isolation);
        java.util.Objects.requireNonNull(policy);
        if(policy.runtimeLimit().compareTo(timeout)>0)
            throw new IllegalArgumentException("Isolation runtime exceeds supervisor deadline");
        return new ProcessSupervisor(command,directory,timeout,inputLimit,outputLimit,isolation,policy);
    }

    private ProcessSupervisor(List<String> command,Path directory,Duration timeout,
            int inputLimit,int outputLimit,ProcessIsolation isolation,IsolationPolicy policy){
        this.isolation=isolation;
        this.policy=policy;
        this.command=List.copyOf(command);
        if(this.command.isEmpty()||!Path.of(this.command.getFirst()).isAbsolute()
                ||!directory.isAbsolute()||timeout.compareTo(Duration.ofMillis(1))<0
                ||timeout.compareTo(Duration.ofMinutes(2))>0
                ||inputLimit<1||inputLimit>MAX_INPUT||outputLimit<1||outputLimit>MAX_OUTPUT)
            throw new IllegalArgumentException("Invalid process settings");
        this.directory=directory;
        this.timeoutNanos=timeout.toNanos();
        this.inputLimit=inputLimit;
        this.outputLimit=outputLimit;
    }

    /** True after launch or cleanup failure; never reset automatically. */
    public boolean isUnavailable(){return unusable;}

    /** Caller must not mutate input during execution. No result from a failed attempt. */
    public byte[] execute(byte[] input)throws IOException{
        if(!slot.tryLock())throw new IOException("Process supervisor already busy");
        try{return executeInSlot(input);}
        finally{slot.unlock();}
    }

    private byte[] executeInSlot(byte[] input)throws IOException{
        if(unusable)throw new IOException("Supervisor unavailable after failed cleanup");
        if(input.length>inputLimit)throw new IOException("Process input exceeds limit");
        if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Process interrupted");
        long deadline=System.nanoTime()+timeoutNanos;
        var builder=new ProcessBuilder(command).directory(directory.toFile())
                .redirectError(ProcessBuilder.Redirect.DISCARD);
        builder.environment().clear();
        // OS process creation itself is synchronous and cannot be forcibly timed out here.
        ExecutorService executor=Executors.newVirtualThreadPerTaskExecutor();
        Process process;
        ProcessSandbox sandbox=null;
        try{
            if(isolation==null){
                process=builder.start();
            }else{
                sandbox=java.util.Objects.requireNonNull(isolation.start(command,directory,policy));
                process=java.util.Objects.requireNonNull(sandbox.process());
            }
        }catch(IOException|RuntimeException|Error failure){
            executor.shutdownNow();
            if(isolation!=null){
                unusable=true;
                if(sandbox!=null){
                    try{sandbox.terminate(Duration.ofSeconds(5));}
                    catch(IOException|RuntimeException|Error cleanup){failure.addSuppressed(cleanup);}
                }
            }
            throw failure;
        }
        boolean interrupted=false;
        Throwable primary=null;
        try{
            var tasks=new ExecutorCompletionService<byte[]>(executor);
            tasks.submit(()->{
                try(var out=process.getOutputStream()){out.write(input);}
                return null;
            });
            tasks.submit(()->{
                try(var in=process.getInputStream()){
                    byte[] result=in.readNBytes(outputLimit+1);
                    if(result.length>outputLimit)throw new IOException("Process output exceeds limit");
                    return result;
                }
            });
            byte[] result=null;
            for(int i=0;i<2;i++){
                var task=tasks.poll(remaining(deadline),TimeUnit.NANOSECONDS);
                if(task==null)throw new IOException("Process deadline exceeded");
                byte[] value=task.get();
                if(value!=null)result=value;
            }
            if(!process.waitFor(remaining(deadline),TimeUnit.NANOSECONDS))
                throw new IOException("Process deadline exceeded");
            if(process.exitValue()!=0||result==null)throw new IOException("Process failed");
            return result;
        }catch(InterruptedException e){
            interrupted=true;
            var failure=new InterruptedIOException("Process interrupted");
            primary=failure;
            throw failure;
        }catch(ExecutionException e){
            var failure=new IOException("Process communication failed");
            primary=failure;
            throw failure;
        }catch(IOException|RuntimeException|Error failure){
            primary=failure;
            throw failure;
        }finally{
            // Kill before waiting on pipe tasks. This is direct-child cleanup only.
            try{
                if(sandbox!=null)sandbox.terminate(Duration.ofSeconds(5));
                else if(process.isAlive())process.destroyForcibly();
                executor.shutdownNow();
                long cleanupDeadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
                boolean exited=false,terminated=false;
                while(System.nanoTime()<cleanupDeadline){
                    try{
                        exited=process.waitFor(Math.max(0,cleanupDeadline-System.nanoTime()),TimeUnit.NANOSECONDS);
                        terminated=executor.awaitTermination(Math.max(0,cleanupDeadline-System.nanoTime()),TimeUnit.NANOSECONDS);
                        break;
                    }catch(InterruptedException e){interrupted=true;}
                }
                if(!exited||!terminated){
                    unusable=true;
                    throw new IOException("Process cleanup incomplete; supervisor disabled");
                }
            }catch(IOException|RuntimeException|Error cleanupFailure){
                executor.shutdownNow();
                unusable=true;
                if(primary!=null)primary.addSuppressed(cleanupFailure);
                else throw cleanupFailure;
            }finally{
                if(interrupted)Thread.currentThread().interrupt();
            }
        }
    }

    private static long remaining(long deadline)throws IOException{
        long remaining=deadline-System.nanoTime();
        if(remaining<=0)throw new IOException("Process deadline exceeded");
        return remaining;
    }
}
