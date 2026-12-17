package dk.dc.riddler.parser.runtime;

import java.io.*;
import java.util.zip.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class OoxmlFormatDetectorTest {
    @Test void detectsWordExcelAndPowerPoint()throws IOException{
        assertEquals(DocxExtractor.MIME,OoxmlFormatDetector.detect(DocxExtractorTest.docx("test")));
        try(var workbook=new XSSFWorkbook();var out=new ByteArrayOutputStream()){
            workbook.createSheet("Sheet1");
            workbook.write(out);
            assertEquals("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                    OoxmlFormatDetector.detect(out.toByteArray()));
        }
        try(var presentation=new XMLSlideShow();var out=new ByteArrayOutputStream()){
            presentation.createSlide();
            presentation.write(out);
            assertEquals("application/vnd.openxmlformats-officedocument.presentationml.presentation",
                    OoxmlFormatDetector.detect(out.toByteArray()));
        }
    }

    @Test void rejectsOrdinaryZip()throws IOException{
        var out=new ByteArrayOutputStream();
        try(var zip=new ZipOutputStream(out)){
            zip.putNextEntry(new ZipEntry("sample.txt"));
            zip.write(new byte[]{1,2,3});
            zip.closeEntry();
        }
        assertThrows(IOException.class,()->OoxmlFormatDetector.detect(out.toByteArray()));
    }
}
