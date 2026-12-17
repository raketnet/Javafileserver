package dk.dc.riddler.service.processing;

import dk.dc.riddler.core.cas.TenantId;
import dk.dc.riddler.core.processing.*;
import java.io.*;
import java.time.Duration;
import java.util.Objects;
import java.util.UUID;

/** Synchronous single-slot execution unit. Scheduling and shutdown belong to its owner. */
public final class ProcessingWorker {
    private final ProcessingJobRepository jobs;
    private final ProcessingContentReader reader;
    private final ProcessorFactory factory;
    private final TenantId tenant;
    private final String processor,revision;
    private final int maxAttempts;
    private final Duration lease,retryDelay;
    private final long maxBytes;

    public ProcessingWorker(ProcessingJobRepository jobs,ProcessingContentReader reader,
                            ProcessorFactory factory,TenantId tenant,String processor,String revision,
                            int maxAttempts,Duration lease,Duration retryDelay,long maxBytes){
        this.jobs=Objects.requireNonNull(jobs);
        this.reader=Objects.requireNonNull(reader);
        this.factory=Objects.requireNonNull(factory);
        new ProcessingJobId(tenant,new UUID(0,0),processor,revision);
        if(maxAttempts<1||maxAttempts>100||maxBytes<1||maxBytes==Long.MAX_VALUE
                ||lease.compareTo(Duration.ofMillis(1))<0||lease.compareTo(Duration.ofHours(1))>0
                ||retryDelay.isNegative()||retryDelay.compareTo(Duration.ofHours(1))>0)
            throw new IllegalArgumentException("Invalid worker limits");
        this.tenant=tenant;this.processor=processor;this.revision=revision;
        this.maxAttempts=maxAttempts;this.lease=lease;this.retryDelay=retryDelay;this.maxBytes=maxBytes;
    }

    /** At most one claim per slot. Never prefetch work that may expire in a queue. */
    public synchronized boolean runOnce() throws IOException{
        return runOnce(ProcessingTelemetry.NONE);
    }

    synchronized boolean runOnce(ProcessingTelemetry telemetry)throws IOException{
        java.util.List<ProcessingClaim> claimed;
        try{claimed=jobs.claim(tenant,processor,revision,1,maxAttempts,lease);}
        catch(IOException|RuntimeException e){record(telemetry,ProcessingTelemetry.Transition.REPOSITORY_ERROR);throw e;}
        if(claimed.isEmpty())return false;
        if(claimed.size()!=1)throw new IOException("Unexpected claim count");
        var claim=claimed.getFirst();
        var id=claim.jobId();
        if(!tenant.equals(id.tenant())||!processor.equals(id.processorId())||!revision.equals(id.revision()))
            throw new IOException("Unexpected claim identity");
        ProcessingResult result;
        try(var handle=reader.open(id)){
            var file=handle.metadata();
            if(!id.fileId().equals(file.id())||file.size()<0||file.size()>maxBytes)
                throw new IOException("Invalid processing content");
            var input=new ObservedInput(handle.content(),file.size());
            try(var adapter=factory.open(id)){
                result=Objects.requireNonNull(adapter.process(id,file,input));
                if(!id.equals(result.jobId())||input.failed)
                    throw new IOException("Invalid processing result");
                if(result.verdict()==ProcessingResult.Verdict.CLEAN
                        &&(input.count!=file.size()||(!input.eof&&input.read()!=-1)))
                    throw new IOException("Incomplete scan");
            }
        }catch(IOException|RuntimeException failure){
            boolean accepted;
            try{accepted=jobs.fail(claim,maxAttempts,retryDelay);}
            catch(IOException|RuntimeException e){record(telemetry,ProcessingTelemetry.Transition.REPOSITORY_ERROR);throw e;}
            record(telemetry,!accepted?ProcessingTelemetry.Transition.FENCED:
                    claim.attempt()>=maxAttempts?ProcessingTelemetry.Transition.FAILED:ProcessingTelemetry.Transition.RETRY);
            return true;
        }
        // Do not turn an ambiguous database completion into a new failure transition.
        boolean accepted;
        try{accepted=jobs.complete(claim,result);}
        catch(IOException|RuntimeException e){record(telemetry,ProcessingTelemetry.Transition.REPOSITORY_ERROR);throw e;}
        record(telemetry,accepted?ProcessingTelemetry.Transition.COMPLETED:ProcessingTelemetry.Transition.FENCED);
        return true;
    }

    private static void record(ProcessingTelemetry telemetry,ProcessingTelemetry.Transition transition){
        try{telemetry.transition(transition);}catch(RuntimeException ignored){/* Observability is not a job transition. */}
    }

    /** Non-owning input; enforces expected size and records failures even if swallowed. */
    private static final class ObservedInput extends InputStream{
        private final InputStream source;
        private final long expected;
        private long count;
        private boolean eof,failed;
        ObservedInput(InputStream source,long expected){this.source=source;this.expected=expected;}
        private void account(int n)throws IOException{
            if(n<0){eof=true;if(count!=expected){failed=true;throw new IOException("Truncated content");}}
            else if(n>expected-count){failed=true;throw new IOException("Oversized content");}
            else count+=n;
        }
        @Override public int read()throws IOException{
            if(failed)throw new IOException("Content read failed");
            try{int n=source.read();account(n<0?-1:1);return n;}
            catch(IOException|RuntimeException e){failed=true;throw e;}
        }
        @Override public int read(byte[] b,int off,int len)throws IOException{
            Objects.checkFromIndexSize(off,len,b.length);
            if(len==0)return 0;
            if(failed)throw new IOException("Content read failed");
            try{int n=source.read(b,off,(int)Math.min(len,expected-count+1));account(n);return n;}
            catch(IOException|RuntimeException e){failed=true;throw e;}
        }
    }
}
