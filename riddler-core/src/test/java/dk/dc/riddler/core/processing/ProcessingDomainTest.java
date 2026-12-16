package dk.dc.riddler.core.processing;

import dk.dc.riddler.core.cas.TenantId;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ProcessingDomainTest {
    private final Instant now=Instant.parse("2026-01-01T00:00:00Z");
    private final ProcessingJobId id=new ProcessingJobId(new TenantId(UUID.randomUUID()),UUID.randomUUID(),"scanner","v1");

    @Test void logicalIdentityAndRevisionMatter(){
        assertNotEquals(id,new ProcessingJobId(id.tenant(),id.fileId(),id.processorId(),"v2"));
        assertNotEquals(id,new ProcessingJobId(new TenantId(UUID.randomUUID()),id.fileId(),id.processorId(),id.revision()));
        assertThrows(IllegalArgumentException.class,()->new ProcessingJobId(id.tenant(),id.fileId(),"../scanner","v1"));
    }

    @Test void runningClaimMustMatchJobAndAttempt(){
        var pending=ProcessingJob.pending(id,now);
        assertEquals(ProcessingStatus.PENDING,pending.status());
        var claim=new ProcessingClaim(id,UUID.randomUUID(),1,now.plusSeconds(30));
        var job=new ProcessingJob(id,ProcessingStatus.RUNNING,1,now,now,null,claim);
        assertEquals(claim,job.claim());
        assertThrows(IllegalArgumentException.class,()->new ProcessingJob(id,ProcessingStatus.RUNNING,2,now,now,null,claim));
        assertThrows(IllegalArgumentException.class,()->new ProcessingJob(id,ProcessingStatus.COMPLETED,1,now,now,null,claim));
        assertThrows(IllegalArgumentException.class,()->new ProcessingJob(id,ProcessingStatus.RUNNING,1,now,now.plusSeconds(30),null,claim));
        assertThrows(IllegalArgumentException.class,()->new ProcessingJob(id,ProcessingStatus.RETRY,1,now,now,null,null));
    }

    @Test void completedDoesNotImplyCleanAndResultsAreBounded(){
        var job=new ProcessingJob(id,ProcessingStatus.COMPLETED,1,now,now,null,null);
        assertTrue(job.status().terminal());
        var attrs=new HashMap<String,String>();
        attrs.put("name","secret");
        var result=new ProcessingResult(id,"1",now,ProcessingResult.Verdict.INCONCLUSIVE,attrs);
        attrs.clear();
        assertEquals("secret",result.attributes().get("name"));
        assertThrows(UnsupportedOperationException.class,()->result.attributes().clear());
        assertFalse(result.toString().contains("secret"));
        assertThrows(IllegalArgumentException.class,()->new ProcessingResult(id,"1",now,
                ProcessingResult.Verdict.INCONCLUSIVE,Map.of("x","a".repeat(4097))));
        assertThrows(IllegalArgumentException.class,()->new ProcessingResult(id,"1",now,
                ProcessingResult.Verdict.INCONCLUSIVE,Map.of("a","x".repeat(4096),"b","x".repeat(4096),
                    "c","x".repeat(4096),"d","x".repeat(4096))));
    }
}
