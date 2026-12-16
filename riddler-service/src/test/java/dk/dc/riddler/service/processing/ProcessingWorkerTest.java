package dk.dc.riddler.service.processing;

import dk.dc.riddler.core.FileRecord;
import dk.dc.riddler.core.cas.TenantId;
import dk.dc.riddler.core.processing.*;
import dk.dc.riddler.service.DownloadHandle;
import java.io.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ProcessingWorkerTest {
    private final ProcessingJobId id=new ProcessingJobId(new TenantId(UUID.randomUUID()),UUID.randomUUID(),"scan","v1");
    private final ProcessingClaim claim=new ProcessingClaim(id,UUID.randomUUID(),1,Instant.now().plusSeconds(60));
    private final FileRecord file=new FileRecord(id.fileId(),"test","text/plain",3,"a".repeat(64),Instant.now());
    private static final class Jobs implements ProcessingJobRepository{
        ProcessingClaim claim; ProcessingResult result; int failures;
        boolean accepted=true;
        public List<ProcessingClaim> claim(TenantId t,String p,String r,int l,int m,Duration d){
            assertEquals(1,l);var c=claim;claim=null;return c==null?List.of():List.of(c);
        }
        public boolean complete(ProcessingClaim c,ProcessingResult r){if(accepted)result=r;return accepted;}
        public boolean fail(ProcessingClaim c,int m,Duration d){failures++;return accepted;}
        public List<ProcessingJob> list(TenantId t,UUID f,int l,int o){throw new UnsupportedOperationException();}
        public Optional<ProcessingResult> result(ProcessingJobId i){return Optional.ofNullable(result);}
    }
    private void run(byte[] bytes,boolean consume,boolean expectClean)throws Exception{
        var jobs=new Jobs();jobs.claim=claim;
        boolean[] closed={false,false};
        var worker=new ProcessingWorker(jobs,j->new DownloadHandle(file,new ByteArrayInputStream(bytes){
            public void close(){closed[0]=true;}
        }),j->new ContentProcessor(){
            public ProcessingResult process(ProcessingJobId i,FileRecord f,InputStream input)throws IOException{
                if(consume)input.readAllBytes();
                return new ProcessingResult(i,"test",Instant.now(),ProcessingResult.Verdict.CLEAN,Map.of());
            }
            public void close(){closed[1]=true;}
        },id.tenant(),id.processorId(),id.revision(),3,Duration.ofMinutes(1),Duration.ZERO,10);
        var transitions=new ArrayList<ProcessingTelemetry.Transition>();
        var telemetry=new ProcessingTelemetry(){
            public void tick(Outcome outcome,long nanos){}
            public void transition(Transition transition){transitions.add(transition);}
        };
        assertTrue(worker.runOnce(telemetry));assertFalse(worker.runOnce(telemetry));
        assertEquals(List.of(expectClean?ProcessingTelemetry.Transition.COMPLETED:ProcessingTelemetry.Transition.RETRY),transitions);
        assertTrue(closed[0]);assertTrue(closed[1]);
        assertEquals(expectClean,jobs.result!=null);
        assertEquals(expectClean?0:1,jobs.failures);
    }
    @Test void completeScanClosesResources()throws Exception{run(new byte[]{1,2,3},true,true);}
    @Test void incompleteScanRejected()throws Exception{run(new byte[]{1,2,3},false,false);}
    @Test void truncatedScanRejected()throws Exception{run(new byte[]{1,2},true,false);}
    @Test void oversizedScanRejected()throws Exception{run(new byte[]{1,2,3,4},true,false);}
}
