package dk.dc.riddler.processing.tika;

import dk.dc.riddler.parser.protocol.ParserProtocol;
import dk.dc.riddler.parser.protocol.ParserResponse;

import dk.dc.riddler.core.FileRecord;
import dk.dc.riddler.core.processing.*;
import dk.dc.riddler.processing.process.ProcessSupervisor;
import java.io.*;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Semaphore;

/** Experimental adapter; not registered for server use or qualified as an OS sandbox. */
public final class IsolatedTikaProcessor implements ContentProcessor {
    private static final ParserCapacity DEFAULT_CAPACITY=new ParserCapacity(1);
    private final Exchange exchange;
    private final ParserCapacity capacity;
    private final Semaphore slot=new Semaphore(1);

    @FunctionalInterface
    interface Exchange {
        byte[] execute(byte[] request) throws IOException;
    }

    public IsolatedTikaProcessor(ProcessSupervisor supervisor){
        this(supervisor,DEFAULT_CAPACITY);
    }

    public IsolatedTikaProcessor(ProcessSupervisor supervisor,ParserCapacity capacity){
        this(fencedExchange(supervisor,capacity),capacity);
    }

    private static Exchange fencedExchange(ProcessSupervisor supervisor,ParserCapacity capacity){
        Objects.requireNonNull(supervisor);
        Objects.requireNonNull(capacity);
        return request->{
            try{return supervisor.execute(request);}
            finally{if(supervisor.isUnavailable())capacity.disable();}
        };
    }

    IsolatedTikaProcessor(Exchange exchange){
        this(exchange,new ParserCapacity(1));
    }

    IsolatedTikaProcessor(Exchange exchange,ParserCapacity capacity){
        this.exchange=Objects.requireNonNull(exchange);
        this.capacity=Objects.requireNonNull(capacity);
    }

    @Override public ProcessingResult process(ProcessingJobId job,FileRecord file,InputStream content)
            throws IOException {
        if(!slot.tryAcquire())throw new IOException("Parser adapter already busy");
        try{
            if(!capacity.tryAcquire())throw new IOException("Parser capacity exhausted");
            try{return processInSlot(job,file,content);}
            finally{capacity.release();}
        }finally{slot.release();}
    }

    private ProcessingResult processInSlot(ProcessingJobId job,FileRecord file,InputStream content)
            throws IOException {
        if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Parser interrupted");
        if(!job.fileId().equals(file.id()))throw new IOException("Invalid processing content");
        ParserProtocol.validateLength(file.size(),ParserProtocol.MAX_INPUT);
        // Synchronous bounded staging: caller retains stream ownership.
        // Staging is outside the process deadline and requires separate qualification.
        byte[] response=exchange.execute(ParserProtocol.encodeRequest(content,file.size()));
        if(response==null||response.length>ParserProtocol.MAX_RESPONSE+ParserProtocol.RESPONSE_HEADER_SIZE)
            throw new IOException("Invalid parser response frame");
        var parsed=ParserResponse.parse(ParserProtocol.readResponse(new ByteArrayInputStream(response)));
        return new ProcessingResult(job,"RDP1/Tika 4.3.0",Instant.now(),
                ProcessingResult.Verdict.NOT_APPLICABLE,
                Map.of("detectedMimeType",parsed.detectedMimeType(),
                        "text",parsed.text(),"truncated",Boolean.toString(parsed.truncated())));
    }
}
