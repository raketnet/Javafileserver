package dk.dc.riddler.parser.protocol;

import java.io.IOException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ParserResponseTest {
    private static String response(String text){
        return "{\"detectedMimeType\":\"text/plain\",\"text\":\""+text+"\",\"truncated\":false}";
    }

    @Test void acceptsValidResponse() throws IOException {
        var result=ParserResponse.parse(response("æøå"));
        assertEquals("text/plain",result.detectedMimeType());
        assertEquals("æøå",result.text());
        assertFalse(result.truncated());
        assertEquals(4096,ParserResponse.parse(response("x".repeat(4096))).text().length());
    }

    @Test void rejectsInvalidSchema(){
        String valid=response("secret-document");
        for(String invalid:new String[]{
                "{}", "[]", valid+"{}", valid.replace("false","\"false\""),
                valid.replace("\"text\":\"secret-document\",",""),
                valid.replace("\"truncated\":false","\"truncated\":false,\"truncated\":true"),
                valid.replace("\"truncated\":false","\"truncated\":false,\"unknown\":1"),
                valid.replace("\"secret-document\"","null"),
                valid.replace("text/plain"," "),
                valid.substring(0,valid.length()-1),
                response("x".repeat(4097)),
                response("\\uD800")
        }){
            var error=assertThrows(IOException.class,()->ParserResponse.parse(invalid));
            assertEquals("Invalid parser response",error.getMessage());
            assertNull(error.getCause());
        }
    }

    @Test void rejectsOversizeEncodedResponse(){
        assertThrows(IOException.class,()->ParserResponse.parse("æ".repeat(20000)));
    }
}
