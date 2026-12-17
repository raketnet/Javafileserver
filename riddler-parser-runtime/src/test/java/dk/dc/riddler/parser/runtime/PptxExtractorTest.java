package dk.dc.riddler.parser.runtime;

import dk.dc.riddler.parser.protocol.ParserProtocol;
import dk.dc.riddler.parser.protocol.ParserResponse;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import java.io.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PptxExtractorTest {
    static byte[] presentation(String text)throws IOException{
        try(var presentation=new XMLSlideShow();var out=new ByteArrayOutputStream()){
            presentation.createSlide().createTextBox().setText(text);
            presentation.write(out);
            return out.toByteArray();
        }
    }

    @Test void extractsAndRoutesPresentation()throws IOException{
        byte[] bytes=presentation("Riddler PowerPoint test");
        var request=new ByteArrayOutputStream();
        ParserProtocol.writeRequest(request,new ByteArrayInputStream(bytes),bytes.length);
        var response=new ByteArrayOutputStream();
        ParserChildMain.run(new ByteArrayInputStream(request.toByteArray()),response);
        var result=ParserResponse.parse(ParserProtocol.readResponse(new ByteArrayInputStream(response.toByteArray())));
        assertEquals(PptxExtractor.MIME,result.detectedMimeType());
        assertEquals("Riddler PowerPoint test\n",result.text());
        assertFalse(result.truncated());
    }

    @Test void boundsTextAndRejectsOtherPackages()throws IOException{
        var extractor=new PptxExtractor();
        var result=extractor.extract(PptxExtractor.MIME,presentation("hello ".repeat(800)));
        assertEquals(ParserResponse.MAX_TEXT_LENGTH,result.text().length());
        assertTrue(result.truncated());
        assertThrows(IOException.class,()->extractor.extract(PptxExtractor.MIME,XlsxExtractorTest.workbook("wrong format")));
        assertThrows(IOException.class,()->extractor.extract(PptxExtractor.MIME,new byte[]{1,2,3}));
    }
}
