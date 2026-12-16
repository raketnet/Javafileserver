package dk.dc.riddler.processing.tika;

import dk.dc.riddler.core.FileRecord;
import dk.dc.riddler.core.processing.*;
import org.apache.tika.io.TikaInputStream;
import org.apache.tika.metadata.Metadata;
import org.apache.tika.mime.MimeTypes;
import org.apache.tika.parser.ParseContext;
import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.Map;

/** Prefix-only MIME observation, not document validation or malware scanning. */
public final class TikaContentProcessor implements ContentProcessor {
    static final int PREFIX_LIMIT=65536;
    private final MimeTypes detector=MimeTypes.getDefaultMimeTypes();

    @Override public ProcessingResult process(ProcessingJobId job,FileRecord file,InputStream content)
            throws IOException {
        if(!job.fileId().equals(file.id())||file.size()<0)
            throw new IOException("Invalid processing content");
        int length=(int)Math.min(file.size(),PREFIX_LIMIT);
        byte[] prefix=content.readNBytes(length);
        if(prefix.length!=length)throw new IOException("Truncated detection input");
        String mime;
        try(var sample=TikaInputStream.get(prefix)){
            mime=detector.detect(sample,new Metadata(),new ParseContext()).toString();
        }
        return new ProcessingResult(job,"Apache Tika 4.3.0",Instant.now(),
                ProcessingResult.Verdict.NOT_APPLICABLE,
                Map.of("detectedMimeType",mime,"sampleBytes",Integer.toString(length),
                        "sampleLimited",Boolean.toString(file.size()>length)));
    }
}
