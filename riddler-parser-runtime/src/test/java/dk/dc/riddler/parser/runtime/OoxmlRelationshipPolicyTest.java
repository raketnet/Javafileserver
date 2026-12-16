package dk.dc.riddler.parser.runtime;

import org.apache.poi.openxml4j.opc.OPCPackage;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import java.io.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class OoxmlRelationshipPolicyTest {
    @Test void acceptsOrdinaryWordDocument()throws IOException{
        assertEquals(DocxExtractor.MIME,OoxmlFormatDetector.detect(DocxExtractorTest.docx("normal")));
    }

    @Test void rejectsExternalPartRelationship()throws IOException{
        try(var doc=new XWPFDocument();var out=new ByteArrayOutputStream()){
            doc.createParagraph().createRun().setText("test");
            doc.getPackagePart().addExternalRelationship("https://example.invalid/document",
                "http://schemas.openxmlformats.org/officeDocument/2006/relationships/hyperlink");
            doc.write(out);
            assertThrows(IOException.class,()->OoxmlFormatDetector.detect(out.toByteArray()));
        }
    }

    @Test void rejectsExternalRootRelationship()throws IOException{
        try(var doc=new XWPFDocument();var out=new ByteArrayOutputStream()){
            doc.createParagraph().createRun().setText("test");
            doc.getPackage().addExternalRelationship("https://example.invalid/data",
                "http://schemas.openxmlformats.org/officeDocument/2006/relationships/externalLink");
            doc.write(out);
            assertThrows(IOException.class,()->OoxmlFormatDetector.detect(out.toByteArray()));
        }
    }
}
