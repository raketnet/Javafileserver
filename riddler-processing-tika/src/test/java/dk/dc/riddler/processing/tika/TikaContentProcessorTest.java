package dk.dc.riddler.processing.tika;

import dk.dc.riddler.core.FileRecord;
import dk.dc.riddler.core.cas.TenantId;
import dk.dc.riddler.core.processing.*;
import org.junit.jupiter.api.Test;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class TikaContentProcessorTest {
    private final UUID id=UUID.randomUUID();
    private final ProcessingJobId job=new ProcessingJobId(new TenantId(UUID.randomUUID()),id,"tika","v1");

    private FileRecord file(long size){
        return new FileRecord(id,"misleading.txt","text/plain",size,"",Instant.now());
    }

    @Test void detectsPdfPrefixWithoutTrustingNameOrType() throws IOException {
        byte[] bytes="%PDF-1.7\n".getBytes(StandardCharsets.US_ASCII);
        var result=new TikaContentProcessor().process(job,file(bytes.length),new ByteArrayInputStream(bytes));
        assertEquals("application/pdf",result.attributes().get("detectedMimeType"));
        assertEquals(ProcessingResult.Verdict.NOT_APPLICABLE,result.verdict());
        assertEquals(job,result.jobId());
    }

    @Test void boundsReadsAndDoesNotCloseCallerInput() throws IOException {
        byte[] bytes=new byte[TikaContentProcessor.PREFIX_LIMIT+10];
        var input=new ByteArrayInputStream(bytes){
            @Override public void close(){fail("Caller owns input");}
        };
        var result=new TikaContentProcessor().process(job,file(bytes.length),input);
        assertEquals(10,input.available());
        assertEquals("true",result.attributes().get("sampleLimited"));
        assertEquals("65536",result.attributes().get("sampleBytes"));
    }

    @Test void rejectsShortSample() {
        assertThrows(IOException.class,()->new TikaContentProcessor().process(job,file(10),
                new ByteArrayInputStream(new byte[1])));
    }
}
