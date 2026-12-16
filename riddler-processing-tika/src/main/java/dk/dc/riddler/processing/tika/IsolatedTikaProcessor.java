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

/** Experimental adapter; not registered for server use or qualified as an OS sandbox. */
public final class IsolatedTikaProcessor implements ContentProcessor {
    private final Exchange exchange;

    @FunctionalInterface
    interface Exchange {
        byte[] execute(byte[] request) throws IOException;
    }

    public IsolatedTikaProcessor(ProcessSupervisor supervisor){
        this(Objects.requireNonNull(supervisor)::execute);
    }

    IsolatedTikaProcessor(Exchange exchange){
        this.exchange=Objects.requireNonNull(exchange);
    }

    @Override public ProcessingResult process(ProcessingJobId job,FileRecord file,InputStream content)
            throws IOException {
        if(!job.fileId().equals(file.id()))throw new IOException("Invalid processing content");
        ParserProtocol.validateLength(file.size(),ParserProtocol.MAX_INPUT);
        // Synchronous bounded staging: caller retains stream ownership.
        // Staging is outside the process deadline and requires separate qualification.
        var request=new ByteArrayOutputStream((int)file.size()+12);
        ParserProtocol.writeRequest(request,content,file.size());
        byte[] response=exchange.execute(request.toByteArray());
        if(response==null||response.length>ParserProtocol.MAX_RESPONSE+8)
            throw new IOException("Invalid parser response frame");
        var parsed=ParserResponse.parse(ParserProtocol.readResponse(new ByteArrayInputStream(response)));
        return new ProcessingResult(job,"RDP1/Tika 4.3.0",Instant.now(),
                ProcessingResult.Verdict.NOT_APPLICABLE,
                Map.of("detectedMimeType",parsed.detectedMimeType(),
                        "text",parsed.text(),"truncated",Boolean.toString(parsed.truncated())));
    }
}
