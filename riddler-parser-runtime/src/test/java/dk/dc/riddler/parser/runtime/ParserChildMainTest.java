package dk.dc.riddler.parser.runtime;

import dk.dc.riddler.parser.protocol.ParserProtocol;
import dk.dc.riddler.parser.protocol.ParserResponse;

import java.io.*;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ParserChildMainTest {
    private static ParserResponse extract(byte[] bytes)throws IOException{
        var request=new ByteArrayOutputStream();
        ParserProtocol.writeRequest(request,new ByteArrayInputStream(bytes),bytes.length);
        var response=new ByteArrayOutputStream();
        ParserChildMain.run(new ByteArrayInputStream(request.toByteArray()),response);
        return ParserResponse.parse(ParserProtocol.readResponse(new ByteArrayInputStream(response.toByteArray())));
    }

    @Test void extractsPlainText()throws IOException{
        var result=extract("Hello world\n".getBytes(StandardCharsets.UTF_8));
        assertEquals("text/plain",result.detectedMimeType());
        assertEquals("Hello world\n",result.text());
        assertFalse(result.truncated());
    }

    @Test void truncatesLongText()throws IOException{
        var result=extract("hello ".repeat(1000).getBytes(StandardCharsets.UTF_8));
        assertEquals(4096,result.text().length());
        assertTrue(result.truncated());
    }

    @Test void routesValidPdf()throws IOException{
        var result=extract(PdfExtractorTest.pdf(1,false));
        assertEquals("application/pdf",result.detectedMimeType());
        assertTrue(result.text().contains("Riddler PDF extraction test line"));
    }

    @Test void rejectsBrokenPdf(){
        assertThrows(IOException.class,()->extract("%PDF-1.7\n".getBytes(StandardCharsets.US_ASCII)));
    }
}
