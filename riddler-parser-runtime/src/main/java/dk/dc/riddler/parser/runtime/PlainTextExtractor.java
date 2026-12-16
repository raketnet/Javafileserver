package dk.dc.riddler.parser.runtime;

import dk.dc.riddler.parser.protocol.ParserResponse;
import java.io.*;
import java.nio.charset.*;

/** Strict UTF-8 extraction, including validation beyond the retained prefix. */
final class PlainTextExtractor implements DocumentExtractor {
    @Override public boolean supports(String mime){
        return "text/plain".equals(mime);
    }

    @Override public ParserResponse extract(String mime,byte[] bytes)throws IOException{
        if(!supports(mime))throw new IOException("Unsupported extraction format");
        var decoder=StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        var text=new StringBuilder(ParserResponse.MAX_TEXT_LENGTH);
        boolean truncated=false;
        try(var reader=new InputStreamReader(new ByteArrayInputStream(bytes),decoder)){
            char[] buffer=new char[2048];
            int count;
            while((count=reader.read(buffer))!=-1){
                int accepted=Math.min(count,ParserResponse.MAX_TEXT_LENGTH-text.length());
                text.append(buffer,0,accepted);
                if(accepted<count)truncated=true;
            }
        }
        if(!text.isEmpty()&&Character.isHighSurrogate(text.charAt(text.length()-1))){
            text.setLength(text.length()-1);
            truncated=true;
        }
        return new ParserResponse(mime,text.toString(),truncated);
    }
}
