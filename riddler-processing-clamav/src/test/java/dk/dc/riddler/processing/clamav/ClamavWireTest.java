package dk.dc.riddler.processing.clamav;

import dk.dc.riddler.core.FileRecord;
import dk.dc.riddler.core.cas.TenantId;
import dk.dc.riddler.core.processing.ProcessingJobId;
import dk.dc.riddler.core.processing.ProcessingResult.Verdict;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ClamavWireTest {
    private static final byte[] CONTENT="Riddler scanner integration".repeat(1000)
            .getBytes(StandardCharsets.UTF_8);

    @Test void transmitsCompleteInputAndMapsClean()throws Exception{
        assertEquals(Verdict.CLEAN,exchange("stream: OK\0"));
    }

    @Test void mapsInfected()throws Exception{
        assertEquals(Verdict.INFECTED,exchange("stream: Test-Signature FOUND\0"));
    }

    @Test void rejectsScannerErrorAndPrematureEof(){
        assertThrows(IOException.class,()->exchange("stream: scanner ERROR\0"));
        assertThrows(IOException.class,()->exchange("stream: OK"));
    }

    private Verdict exchange(String response)throws Exception{
        try(var listener=new ServerSocket(0,1,InetAddress.getByAddress(new byte[]{127,0,0,1}));
            var executor=Executors.newVirtualThreadPerTaskExecutor()){
            listener.setSoTimeout(5000);
            var server=executor.submit(()->{
                try(var client=listener.accept()){
                    client.setSoTimeout(5000);
                    var in=new DataInputStream(client.getInputStream());
                    assertArrayEquals("zINSTREAM\0".getBytes(StandardCharsets.US_ASCII),
                            in.readNBytes(10));
                    var received=new ByteArrayOutputStream();
                    int chunks=0;
                    while(true){
                        int size=in.readInt();
                        if(size==0)break;
                        assertTrue(size>0&&size<=8192);
                        assertTrue(++chunks<=10);
                        byte[] chunk=in.readNBytes(size);
                        assertEquals(size,chunk.length);
                        received.write(chunk);
                    }
                    assertArrayEquals(CONTENT,received.toByteArray());
                    client.getOutputStream().write(response.getBytes(StandardCharsets.US_ASCII));
                }
                return null;
            });
            UUID id=UUID.randomUUID();
            var job=new ProcessingJobId(new TenantId(UUID.randomUUID()),id,"clamav","v1");
            var file=new FileRecord(id,"sample.txt","text/plain",CONTENT.length,"",Instant.now());
            try{
                return new ClamavProcessor(listener.getLocalPort())
                        .process(job,file,new ByteArrayInputStream(CONTENT)).verdict();
            }finally{
                server.get(10,TimeUnit.SECONDS);
            }
        }
    }
}
