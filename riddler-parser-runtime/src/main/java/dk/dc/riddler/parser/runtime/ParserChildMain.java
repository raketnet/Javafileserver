package dk.dc.riddler.parser.runtime;

import dk.dc.riddler.parser.protocol.ParserProtocol;
import dk.dc.riddler.parser.protocol.ParserResponse;

import org.apache.tika.io.TikaInputStream;
import org.apache.tika.metadata.Metadata;
import org.apache.tika.mime.MimeTypes;
import org.apache.tika.parser.ParseContext;
import java.io.*;
import java.util.List;

/** Experimental child entry point. Supports explicitly selected document formats. */
public final class ParserChildMain {
    private static final List<DocumentExtractor> EXTRACTORS=List.of(new PlainTextExtractor(),new PdfExtractor(),new DocxExtractor(),new XlsxExtractor(),new PptxExtractor());

    private ParserChildMain(){}

    public static void main(String[] args){
        try{
            if(args.length!=0)throw new IOException("Unexpected arguments");
            run(System.in,System.out);
        }catch(IOException|RuntimeException failure){
            // Do not disclose document contents or parser exception details.
            System.exit(2);
        }
    }

    static void run(InputStream input,OutputStream output)throws IOException{
        byte[] bytes=ParserProtocol.decodeRequest(input);
        String mime;
        try(var sample=TikaInputStream.get(bytes)){
            mime=MimeTypes.getDefaultMimeTypes().detect(sample,new Metadata(),new ParseContext()).toString();
        }
        ParserResponse result;
        if(OoxmlFormatDetector.candidate(mime)){
            result=OoxmlFormatDetector.withPackage(bytes,(format,pack)->{
                var extractor=extractor(format);
                if(!(extractor instanceof OoxmlDocumentExtractor office))
                    throw new IOException("Unsupported OOXML format");
                return office.extractPackage(format,pack);
            });
        }else{
            result=extractor(mime).extract(mime,bytes);
        }
        ParserProtocol.writeResponse(output,result.toJson());
    }
    private static DocumentExtractor extractor(String mime)throws IOException{
        return EXTRACTORS.stream().filter(candidate->candidate.supports(mime))
                .findFirst().orElseThrow(()->new IOException("Unsupported extraction format"));
    }
}
