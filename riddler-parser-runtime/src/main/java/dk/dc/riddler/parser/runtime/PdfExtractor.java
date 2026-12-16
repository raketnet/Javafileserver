package dk.dc.riddler.parser.runtime;

import dk.dc.riddler.parser.protocol.ParserResponse;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import java.io.IOException;
import java.io.Writer;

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
            var output=new BoundedWriter();
            new PDFTextStripper().writeText(document,output);
            return output.result(mime);
        }catch(IOException|RuntimeException failure){
            // Do not retain potentially content-bearing library exceptions.
            throw new IOException("PDF extraction failed");
        }
    }

    private static final class BoundedWriter extends Writer {
        private final StringBuilder text=new StringBuilder(ParserResponse.MAX_TEXT_LENGTH);
        private boolean truncated;

        @Override public void write(char[] chars,int offset,int length){
            int accepted=Math.min(length,ParserResponse.MAX_TEXT_LENGTH-text.length());
            text.append(chars,offset,accepted);
            if(accepted<length)truncated=true;
        }

        @Override public void flush(){}
        @Override public void close(){}

        ParserResponse result(String mime){
            if(!text.isEmpty()&&Character.isHighSurrogate(text.charAt(text.length()-1))){
                text.setLength(text.length()-1);
                truncated=true;
            }
            return new ParserResponse(mime,text.toString(),truncated);
        }
    }
}
