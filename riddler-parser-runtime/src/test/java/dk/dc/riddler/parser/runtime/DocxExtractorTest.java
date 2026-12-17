package dk.dc.riddler.parser.runtime;

import dk.dc.riddler.parser.protocol.ParserProtocol;
import dk.dc.riddler.parser.protocol.ParserResponse;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import java.io.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DocxExtractorTest {
    static byte[] docx(String text)throws IOException{
        try(var doc=new XWPFDocument();var output=new ByteArrayOutputStream()){
            doc.createParagraph().createRun().setText(text);
            doc.write(output);
            return output.toByteArray();
        }
    }

    @Test void extractsAndRoutesDocument()throws IOException{
        byte[] bytes=docx("Riddler Word test");
        var request=new ByteArrayOutputStream();
        ParserProtocol.writeRequest(request,new ByteArrayInputStream(bytes),bytes.length);
        var response=new ByteArrayOutputStream();
        ParserChildMain.run(new ByteArrayInputStream(request.toByteArray()),response);
        var result=ParserResponse.parse(ParserProtocol.readResponse(new ByteArrayInputStream(response.toByteArray())));
        assertEquals(DocxExtractor.MIME,result.detectedMimeType());
        assertTrue(result.text().contains("Riddler Word test"));
        assertFalse(result.truncated());
    }

    @Test void rejectsNonWordOoxmlPackage()throws IOException{
        try(var workbook=new org.apache.poi.xssf.usermodel.XSSFWorkbook();
            var output=new ByteArrayOutputStream()){
            workbook.createSheet("Sheet1");
            workbook.write(output);
            assertThrows(IOException.class,()->new DocxExtractor().extract(
                    DocxExtractor.MIME,output.toByteArray()));
        }
    }

    @Test void boundsTextAndRejectsBrokenPackage()throws IOException{
        var extractor=new DocxExtractor();
        var result=extractor.extract(DocxExtractor.MIME,docx("hello ".repeat(800)));
        assertEquals(ParserResponse.MAX_TEXT_LENGTH,result.text().length());
        assertTrue(result.truncated());
        assertThrows(IOException.class,()->extractor.extract(DocxExtractor.MIME,new byte[]{1,2,3}));
    }
}
