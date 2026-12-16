package dk.dc.riddler.processing.tika;

import dk.dc.riddler.parser.protocol.ParserProtocol;
import dk.dc.riddler.parser.protocol.ParserResponse;

import dk.dc.riddler.core.FileRecord;
import dk.dc.riddler.core.cas.TenantId;
import dk.dc.riddler.core.processing.*;
import java.io.*;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class IsolatedTikaProcessorTest {
    private final UUID id=UUID.randomUUID();
    private final ProcessingJobId job=new ProcessingJobId(new TenantId(UUID.randomUUID()),id,"tika","v1");

    private FileRecord file(long size){
        return new FileRecord(id,"private-name","text/plain",size,"",Instant.now());
    }

    private static byte[] response(String json)throws IOException{
        var out=new ByteArrayOutputStream();
        ParserProtocol.writeResponse(out,json);
        return out.toByteArray();
    }

    @Test void mapsValidatedResponseAndPreservesStreamOwnership()throws IOException{
        byte[] content={1,2,3};
        var adapter=new IsolatedTikaProcessor(request->{
            var decoded=new ByteArrayOutputStream();
            ParserProtocol.readRequest(new ByteArrayInputStream(request),decoded);
            assertArrayEquals(content,decoded.toByteArray());
            return response("{\"detectedMimeType\":\"text/plain\",\"text\":\"hello\",\"truncated\":false}");
        });
        var input=new ByteArrayInputStream(content){
            @Override public void close(){fail("Caller owns input");}
        };
        var result=adapter.process(job,file(content.length),input);
        assertEquals(job,result.jobId());
        assertEquals("hello",result.attributes().get("text"));
        assertEquals("false",result.attributes().get("truncated"));
        assertEquals(ProcessingResult.Verdict.NOT_APPLICABLE,result.verdict());
    }

    @Test void rejectsInvalidInputBeforeLaunching(){
        var adapter=new IsolatedTikaProcessor(request->{throw new AssertionError("Unexpected launch");});
        assertThrows(IOException.class,()->adapter.process(job,file(ParserProtocol.MAX_INPUT+1L),InputStream.nullInputStream()));
        assertThrows(IOException.class,()->adapter.process(job,file(2),new ByteArrayInputStream(new byte[1])));
        assertThrows(IOException.class,()->adapter.process(job,file(0),new ByteArrayInputStream(new byte[1])));
    }

    @Test void rejectsInvalidResponseAndPropagatesProcessFailure(){
        var malformed=new IsolatedTikaProcessor(request->response("{}"));
        assertThrows(IOException.class,()->malformed.process(job,file(0),InputStream.nullInputStream()));
        var oversized=new IsolatedTikaProcessor(request->new byte[ParserProtocol.MAX_RESPONSE+9]);
        assertThrows(IOException.class,()->oversized.process(job,file(0),InputStream.nullInputStream()));
        var failed=new IsolatedTikaProcessor(request->{throw new IOException("Process failed");});
        assertThrows(IOException.class,()->failed.process(job,file(0),InputStream.nullInputStream()));
    }
}
