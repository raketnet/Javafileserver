package dk.dc.riddler.processing.tika;

import dk.dc.riddler.parser.protocol.ParserProtocol;
import dk.dc.riddler.parser.protocol.ParserResponse;

import dk.dc.riddler.core.FileRecord;
import dk.dc.riddler.core.cas.TenantId;
import dk.dc.riddler.core.processing.*;
import java.io.*;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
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

    @Test void rejectsContentionBeforeReadingInputAndReleasesSlot()throws Exception{
        var entered=new CountDownLatch(1);
        var release=new CountDownLatch(1);
        var failure=new AtomicReference<Throwable>();
        var adapter=new IsolatedTikaProcessor(request->{
            entered.countDown();
            try{
                if(!release.await(10,TimeUnit.SECONDS))throw new IOException("Test deadline");
            }catch(InterruptedException e){
                Thread.currentThread().interrupt();
                throw new InterruptedIOException("Test interrupted");
            }
            return response(new ParserResponse("text/plain","hello",false).toJson());
        });
        Thread caller=Thread.ofPlatform().daemon().start(()->{
            try{adapter.process(job,file(0),InputStream.nullInputStream());}
            catch(Throwable error){failure.set(error);}
        });
        try{
            assertTrue(entered.await(5,TimeUnit.SECONDS));
            var unread=new InputStream(){
                @Override public int read(){throw new AssertionError("Unexpected input read");}
            };
            var error=assertThrows(IOException.class,()->adapter.process(job,file(1),unread));
            assertEquals("Parser adapter already busy",error.getMessage());
        }finally{
            release.countDown();
            caller.join(5000);
        }
        assertFalse(caller.isAlive());
        assertNull(failure.get());
        assertEquals("hello",adapter.process(job,file(0),InputStream.nullInputStream()).attributes().get("text"));
    }

    @Test void sharesCapacityAcrossAdaptersAndReleasesAfterFailure()throws Exception{
        var capacity=new ParserCapacity(1);
        var entered=new CountDownLatch(1);
        var release=new CountDownLatch(1);
        var failure=new AtomicReference<Throwable>();
        var first=new IsolatedTikaProcessor(request->{
            entered.countDown();
            try{
                if(!release.await(10,TimeUnit.SECONDS))throw new IOException("Test deadline");
            }catch(InterruptedException e){
                Thread.currentThread().interrupt();
                throw new InterruptedIOException("Test interrupted");
            }
            throw new IOException("Expected exchange failure");
        },capacity);
        var second=new IsolatedTikaProcessor(request->
                response(new ParserResponse("text/plain","ok",false).toJson()),capacity);
        Thread caller=Thread.ofPlatform().daemon().start(()->{
            try{first.process(job,file(0),InputStream.nullInputStream());}
            catch(Throwable error){failure.set(error);}
        });
        try{
            assertTrue(entered.await(5,TimeUnit.SECONDS));
            var unread=new InputStream(){
                @Override public int read(){throw new AssertionError("Unexpected input read");}
            };
            assertEquals("Parser capacity exhausted",assertThrows(IOException.class,
                    ()->second.process(job,file(1),unread)).getMessage());
        }finally{
            release.countDown();
            caller.join(5000);
        }
        assertFalse(caller.isAlive());
        assertInstanceOf(IOException.class,failure.get());
        assertEquals("Expected exchange failure",failure.get().getMessage());
        assertEquals("ok",second.process(job,file(0),InputStream.nullInputStream()).attributes().get("text"));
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
