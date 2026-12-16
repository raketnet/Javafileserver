package dk.dc.riddler.processing.tika;

import dk.dc.riddler.parser.protocol.ParserProtocol;
import dk.dc.riddler.parser.protocol.ParserResponse;

import com.fasterxml.jackson.core.JsonFactory;
import org.apache.tika.io.TikaInputStream;
import org.apache.tika.metadata.Metadata;
import org.apache.tika.mime.MimeTypes;
import org.apache.tika.parser.ParseContext;
import java.io.*;
import java.nio.charset.*;
import java.nio.ByteBuffer;

/** Experimental child entry point. Only UTF-8 plain text extraction is supported. */
public final class ParserChildMain {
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
        var content=new ByteArrayOutputStream();
        ParserProtocol.readRequest(input,content);
        byte[] bytes=content.toByteArray();
        String mime;
        try(var sample=TikaInputStream.get(bytes)){
            mime=MimeTypes.getDefaultMimeTypes().detect(sample,new Metadata(),new ParseContext()).toString();
        }
        if(!"text/plain".equals(mime))throw new IOException("Unsupported extraction format");
        var decoder=StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        var text=new StringBuilder(4096);
        boolean truncated=false;
        try(var reader=new InputStreamReader(new ByteArrayInputStream(bytes),decoder)){
            char[] buffer=new char[2048];
            int count;
            while((count=reader.read(buffer))!=-1){
                int accepted=Math.min(count,4096-text.length());
                text.append(buffer,0,accepted);
                if(accepted<count)truncated=true;
            }
        }
        if(!text.isEmpty()&&Character.isHighSurrogate(text.charAt(text.length()-1))){
            text.setLength(text.length()-1);
            truncated=true;
        }
        var result=new ParserResponse(mime,text.toString(),truncated);
        var json=new StringWriter();
        try(var generator=new JsonFactory().createGenerator(json)){
            generator.writeStartObject();
            generator.writeStringField("detectedMimeType",result.detectedMimeType());
            generator.writeStringField("text",result.text());
            generator.writeBooleanField("truncated",result.truncated());
            generator.writeEndObject();
        }
        ParserProtocol.writeResponse(output,json.toString());
    }
}
