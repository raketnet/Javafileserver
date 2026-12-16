package dk.dc.riddler.parser.runtime;

import dk.dc.riddler.parser.protocol.ParserResponse;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import java.io.IOException;

/** Text layer only. No rendering, OCR, embedded file extraction or active actions. */
final class PdfExtractor implements DocumentExtractor {
    @Override public boolean supports(String mime){
        return "application/pdf".equals(mime);
    }

    @Override public ParserResponse extract(String mime,byte[] content)throws IOException{
        if(!supports(mime))throw new IOException("Unsupported extraction format");
        try(var document=Loader.loadPDF(content)){
            if(document.isEncrypted())throw new IOException("Encrypted PDF unsupported");
            if(document.getNumberOfPages()>1000)throw new IOException("PDF page limit exceeded");
            var output=new BoundedText();
            new PDFTextStripper().writeText(document,output);
            return output.result(mime);
        }catch(IOException|RuntimeException failure){
            // Do not retain potentially content-bearing library exceptions.
            throw new IOException("PDF extraction failed");
        }
    }

}
