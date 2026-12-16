package dk.dc.riddler.parser.protocol;

import com.fasterxml.jackson.core.*;
import java.io.IOException;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;

/** Strict, bounded response schema; never interprets extracted text as instructions. */
public record ParserResponse(String detectedMimeType,String text,boolean truncated) {
    public static final int MAX_TEXT_LENGTH=4096;
    public static final int MAX_MIME_LENGTH=256;
    private static final JsonFactory JSON=JsonFactory.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .streamReadConstraints(StreamReadConstraints.builder()
                    .maxNestingDepth(2).maxStringLength(MAX_TEXT_LENGTH).maxNameLength(64).build())
            .build();

    public ParserResponse {
        if(detectedMimeType==null||detectedMimeType.isBlank()
                ||detectedMimeType.length()>MAX_MIME_LENGTH||text==null||text.length()>MAX_TEXT_LENGTH
                ||!StandardCharsets.UTF_8.newEncoder().canEncode(detectedMimeType)
                ||!StandardCharsets.UTF_8.newEncoder().canEncode(text))
            throw new IllegalArgumentException("Invalid parser response");
    }

    public String toJson()throws IOException{
        var json=new StringWriter();
        try(var generator=JSON.createGenerator(json)){
            generator.writeStartObject();
            generator.writeStringField("detectedMimeType",detectedMimeType);
            generator.writeStringField("text",text);
            generator.writeBooleanField("truncated",truncated);
            generator.writeEndObject();
        }
        return json.toString();
    }

    public static ParserResponse parse(String json)throws IOException{
        if(json==null||json.length()>ParserProtocol.MAX_RESPONSE
                ||!StandardCharsets.UTF_8.newEncoder().canEncode(json)
                ||json.getBytes(StandardCharsets.UTF_8).length>ParserProtocol.MAX_RESPONSE)
            throw new IOException("Invalid parser response");
        try(var parser=JSON.createParser(json)){
            if(parser.nextToken()!=JsonToken.START_OBJECT)throw invalid();
            String mime=null,text=null;
            Boolean truncated=null;
            while(parser.nextToken()!=JsonToken.END_OBJECT){
                if(parser.currentToken()!=JsonToken.FIELD_NAME)throw invalid();
                String name=parser.currentName();
                JsonToken value=parser.nextToken();
                switch(name){
                    case "detectedMimeType" -> {
                        if(value!=JsonToken.VALUE_STRING)throw invalid();
                        mime=parser.getText();
                    }
                    case "text" -> {
                        if(value!=JsonToken.VALUE_STRING)throw invalid();
                        text=parser.getText();
                    }
                    case "truncated" -> {
                        if(value!=JsonToken.VALUE_TRUE&&value!=JsonToken.VALUE_FALSE)throw invalid();
                        truncated=value==JsonToken.VALUE_TRUE;
                    }
                    default -> throw invalid();
                }
            }
            if(truncated==null||parser.nextToken()!=null)throw invalid();
            return new ParserResponse(mime,text,truncated);
        }catch(IOException|IllegalArgumentException failure){
            // Parser exceptions may contain extracted content; do not retain them.
            throw invalid();
        }
    }

    @Override public String toString(){return "ParserResponse[redacted]";}

    private static IOException invalid(){return new IOException("Invalid parser response");}
}
