package dk.dc.riddler.parser.runtime;

import dk.dc.riddler.parser.protocol.ParserResponse;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.openxml4j.opc.OPCPackage;
import java.io.*;

/** Experimental main-body paragraph extraction; no evaluation or external retrieval. */
final class DocxExtractor implements DocumentExtractor {
    static final String MIME="application/vnd.openxmlformats-officedocument.wordprocessingml.document";

    @Override public boolean supports(String mime){return MIME.equals(mime);}

    @Override public ParserResponse extract(String mime,byte[] content)throws IOException{
        if(!supports(mime))throw new IOException("Unsupported extraction format");
        try{
            // The child is dedicated to one request; these POI settings are JVM-wide.
            OoxmlPackageGuard.configure();
            try(var pack=OPCPackage.open(new ByteArrayInputStream(content))){
                OoxmlPackageGuard.validateWord(pack);
                try(var document=new XWPFDocument(pack)){
                var text=new BoundedText();
                for(var paragraph:document.getParagraphs()){
                    String value=paragraph.getText()+"\n";
                    if(!text.append(value))break;
                }
                return text.result(mime);
                }
            }
        }catch(IOException|RuntimeException|org.apache.poi.openxml4j.exceptions.InvalidFormatException failure){
            throw new IOException("DOCX extraction failed");
        }
    }
}
