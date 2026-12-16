package dk.dc.riddler.processing.tika;

import dk.dc.riddler.core.FileRecord;
import dk.dc.riddler.core.cas.TenantId;
import dk.dc.riddler.core.processing.ProcessingJobId;
import dk.dc.riddler.processing.process.*;
import java.io.*;
import java.nio.file.Path;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ParserCapacityFenceTest {
    @Test void launchFailureFencesOtherAdapters()throws Exception{
        var capacity=new ParserCapacity(1);
        var calls=new AtomicInteger();
        var command=List.of("/fixed-parser");
        var directory=Path.of("/tmp");
        var policy=IsolationPolicy.parserDefaults();
        ProcessIsolation isolation=(c,d,p)->{
            calls.incrementAndGet();
            throw new IOException("Unverified startup");
        };
        var first=new IsolatedTikaProcessor(ProcessSupervisor.isolated(command,directory,
                Duration.ofSeconds(45),26*1024*1024,64*1024,isolation,policy),capacity);
        var second=new IsolatedTikaProcessor(ProcessSupervisor.isolated(command,directory,
                Duration.ofSeconds(45),26*1024*1024,64*1024,isolation,policy),capacity);
        var id=UUID.randomUUID();
        var job=new ProcessingJobId(new TenantId(UUID.randomUUID()),id,"tika-podman","v1");
        var file=new FileRecord(id,"sample.txt","text/plain",1,"a".repeat(64),Instant.now());
        assertThrows(IOException.class,()->first.process(job,file,new ByteArrayInputStream(new byte[]{65})));
        assertThrows(IOException.class,()->second.process(job,file,new ByteArrayInputStream(new byte[]{65})));
        assertEquals(1,calls.get());
    }

    @Test void releasingPermitCannotClearFence(){
        var capacity=new ParserCapacity(1);
        assertTrue(capacity.tryAcquire());
        capacity.disable();
        capacity.release();
        assertFalse(capacity.tryAcquire());
    }
}
