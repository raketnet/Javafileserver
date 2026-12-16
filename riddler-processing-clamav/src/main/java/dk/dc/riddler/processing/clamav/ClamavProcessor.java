package dk.dc.riddler.processing.clamav;

import dk.dc.riddler.core.FileRecord;
import dk.dc.riddler.core.processing.ContentProcessor;
import dk.dc.riddler.core.processing.ProcessingJobId;
import dk.dc.riddler.core.processing.ProcessingResult;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/** Experimental local clamd INSTREAM client. No quarantine or server activation. */
public final class ClamavProcessor implements ContentProcessor {
    private static final long MAX_BYTES=25L*1024*1024;
    private static final int TIMEOUT=30000;
    private final int port;

    public ClamavProcessor(int port){
        if(port<1||port>65535)throw new IllegalArgumentException("Invalid scanner port");
        this.port=port;
    }

    @Override public ProcessingResult process(ProcessingJobId job,FileRecord file,InputStream content)
            throws IOException{
        if(!job.fileId().equals(file.id())||file.size()<0||file.size()>MAX_BYTES)
            throw new IOException("Invalid scan input");
        // Stage bounded input before opening the connection. Caller owns the stream.
        byte[] bytes=content.readNBytes((int)file.size()+1);
        if(bytes.length!=file.size())throw new IOException("Incomplete scan input");
        long deadline=System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(TIMEOUT);
        try(var socket=new Socket()){
            socket.connect(new InetSocketAddress(InetAddress.getByAddress(new byte[]{127,0,0,1}),port),TIMEOUT);
            // Closing the socket bounds blocked network writes as well as reads.
            try(var watchdog=new Deadline(socket,deadline)){
                var out=new DataOutputStream(socket.getOutputStream());
                out.write("zINSTREAM\0".getBytes(StandardCharsets.US_ASCII));
                for(int offset=0;offset<bytes.length;){
                    int count=Math.min(8192,bytes.length-offset);
                    out.writeInt(count);
                    out.write(bytes,offset,count);
                    offset+=count;
                }
                out.writeInt(0);
                out.flush();
                var verdict=readVerdict(socket.getInputStream());
                if(System.nanoTime()-deadline>=0||Thread.currentThread().isInterrupted())
                    throw new IOException("Scan deadline exceeded or interrupted");
                return new ProcessingResult(job,"clamd/INSTREAM",Instant.now(),verdict,Map.of());
            }
        }catch(IOException failure){
            throw new IOException("Scanner exchange failed");
        }
    }

    static ProcessingResult.Verdict readVerdict(InputStream in)throws IOException{
        var reply=new ByteArrayOutputStream();
        for(int i=0;i<4096;i++){
            int b=in.read();
            if(b<0)throw new IOException("Incomplete scanner response");
            if(b==0){
                String value=reply.toString(StandardCharsets.US_ASCII);
                if(value.equals("stream: OK"))return ProcessingResult.Verdict.CLEAN;
                if(value.matches("stream: [A-Za-z0-9._+:-]+ FOUND"))
                    return ProcessingResult.Verdict.INFECTED;
                throw new IOException("Unrecognized scanner response");
            }
            if(b<32||b>126)throw new IOException("Invalid scanner response");
            reply.write(b);
        }
        throw new IOException("Scanner response too large");
    }

    private static final class Deadline implements AutoCloseable {
        private final Thread thread;
        Deadline(Socket socket,long deadline){
            thread=Thread.startVirtualThread(()->{
                try{
                    long remaining=deadline-System.nanoTime();
                    if(remaining>0)TimeUnit.NANOSECONDS.sleep(remaining);
                    socket.close();
                }catch(InterruptedException ignored){
                    Thread.currentThread().interrupt();
                }catch(IOException ignored){}
            });
        }
        @Override public void close(){thread.interrupt();}
    }
}
