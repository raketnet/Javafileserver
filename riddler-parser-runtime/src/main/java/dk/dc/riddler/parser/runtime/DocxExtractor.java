package dk.dc.riddler.parser.runtime;

import dk.dc.riddler.parser.protocol.ParserResponse;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.openxml4j.util.ZipSecureFile;
import java.io.*;

/** Experimental main-body paragraph extraction; no evaluation or external retrieval. */
final class DocxExtractor implements DocumentExtractor {
    static final String MIME="application/vnd.openxmlformats-officedocument.wordprocessingml.document";

    @Override public boolean supports(String mime){return MIME.equals(mime);}

    @Override public ParserResponse extract(String mime,byte[] content)throws IOException{
        if(!supports(mime))throw new IOException("Unsupported extraction format");
        try{
            // The child is dedicated to one request; these POI settings are JVM-wide.
            ZipSecureFile.setMinInflateRatio(0.01);
            ZipSecureFile.setMaxEntrySize(16L*1024*1024);
            ZipSecureFile.setMaxFileCount(1000);
            try(var document=new XWPFDocument(new ByteArrayInputStream(content))){
                if(document.isMacroEnabled())throw new IOException("Macro-enabled document unsupported");
                var text=new StringBuilder(ParserResponse.MAX_TEXT_LENGTH);
                boolean truncated=false;
                for(var paragraph:document.getParagraphs()){
                    String value=paragraph.getText()+"\n";
                    int count=Math.min(value.length(),ParserResponse.MAX_TEXT_LENGTH-text.length());
                    text.append(value,0,count);
                    if(count<value.length()){truncated=true;break;}
                }
                if(!text.isEmpty()&&Character.isHighSurrogate(text.charAt(text.length()-1))){
                    text.setLength(text.length()-1);
                    truncated=true;
                }
                return new ParserResponse(mime,text.toString(),truncated);
            }
        }catch(IOException|RuntimeException failure){
            throw new IOException("DOCX extraction failed");
        }
    }
}
