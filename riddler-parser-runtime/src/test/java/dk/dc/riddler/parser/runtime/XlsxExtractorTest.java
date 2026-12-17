package dk.dc.riddler.parser.runtime;

import dk.dc.riddler.parser.protocol.ParserProtocol;
import dk.dc.riddler.parser.protocol.ParserResponse;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import java.io.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class XlsxExtractorTest {
    static byte[] workbook(String text)throws IOException{
        try(var workbook=new XSSFWorkbook();var out=new ByteArrayOutputStream()){
            var row=workbook.createSheet("Sheet1").createRow(0);
            row.createCell(0).setCellValue(text);
            row.createCell(1).setCellValue(42);
            row.createCell(2).setCellValue(true);
            var formula=row.createCell(3);
            formula.setCellFormula("6*7");
            formula.setCellValue(123);
            workbook.write(out);
            return out.toByteArray();
        }
    }

    @Test void extractsStoredValuesAndRoutesWorkbook()throws IOException{
        byte[] bytes=workbook("Riddler Excel test");
        var request=new ByteArrayOutputStream();
        ParserProtocol.writeRequest(request,new ByteArrayInputStream(bytes),bytes.length);
        var response=new ByteArrayOutputStream();
        ParserChildMain.run(new ByteArrayInputStream(request.toByteArray()),response);
        var result=ParserResponse.parse(ParserProtocol.readResponse(new ByteArrayInputStream(response.toByteArray())));
        assertEquals(XlsxExtractor.MIME,result.detectedMimeType());
        assertEquals("Riddler Excel test\n42.0\ntrue\n123.0\n",result.text());
        assertFalse(result.truncated());
    }

    @Test void boundsTextAndRejectsOtherPackages()throws IOException{
        var extractor=new XlsxExtractor();
        var result=extractor.extract(XlsxExtractor.MIME,workbook("hello ".repeat(800)));
        assertEquals(ParserResponse.MAX_TEXT_LENGTH,result.text().length());
        assertTrue(result.truncated());
        assertThrows(IOException.class,()->extractor.extract(XlsxExtractor.MIME,DocxExtractorTest.docx("wrong format")));
        assertThrows(IOException.class,()->extractor.extract(XlsxExtractor.MIME,new byte[]{1,2,3}));
    }
}
