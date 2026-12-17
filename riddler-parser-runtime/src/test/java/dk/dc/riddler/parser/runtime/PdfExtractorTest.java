package dk.dc.riddler.parser.runtime;

import dk.dc.riddler.parser.protocol.ParserResponse;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.font.*;
import org.apache.pdfbox.pdmodel.encryption.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PdfExtractorTest {
    private final PdfExtractor extractor=new PdfExtractor();

    static byte[] pdf(int lines,boolean encrypted)throws IOException{
        try(var document=new PDDocument();var output=new ByteArrayOutputStream()){
            var page=new PDPage();
            document.addPage(page);
            try(var stream=new PDPageContentStream(document,page)){
                stream.beginText();
                stream.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA),10);
                stream.newLineAtOffset(40,740);
                for(int i=0;i<lines;i++){
                    stream.showText("Riddler PDF extraction test line");
                    stream.newLineAtOffset(0,-10);
                }
                stream.endText();
            }
            if(encrypted){
                var policy=new StandardProtectionPolicy("owner-password","",new AccessPermission());
                policy.setEncryptionKeyLength(128);
                document.protect(policy);
            }
            document.save(output);
            return output.toByteArray();
        }
    }

    @Test void extractsTextLayer()throws IOException{
        var result=extractor.extract("application/pdf",pdf(2,false));
        assertTrue(result.text().contains("Riddler PDF extraction test line"));
        assertFalse(result.truncated());
    }

    @Test void boundsOutput()throws IOException{
        var result=extractor.extract("application/pdf",pdf(200,false));
        assertEquals(ParserResponse.MAX_TEXT_LENGTH,result.text().length());
        assertTrue(result.truncated());
    }

    @Test void rejectsEncryptedAndBrokenDocuments()throws IOException{
        assertThrows(IOException.class,()->extractor.extract("application/pdf",pdf(1,true)));
        assertThrows(IOException.class,()->extractor.extract("application/pdf",
                "%PDF-1.7\n".getBytes(StandardCharsets.US_ASCII)));
    }
}
