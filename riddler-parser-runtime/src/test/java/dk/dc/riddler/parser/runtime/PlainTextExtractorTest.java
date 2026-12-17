package dk.dc.riddler.parser.runtime;

import dk.dc.riddler.parser.protocol.ParserResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PlainTextExtractorTest {
    private final PlainTextExtractor extractor=new PlainTextExtractor();

    @Test void retainsExactLimitWithoutTruncation()throws IOException{
        String text="x".repeat(ParserResponse.MAX_TEXT_LENGTH);
        var result=extractor.extract("text/plain",text.getBytes(StandardCharsets.UTF_8));
        assertEquals(text,result.text());
        assertFalse(result.truncated());
    }

    @Test void neverSplitsSurrogatePair()throws IOException{
        String prefix="x".repeat(ParserResponse.MAX_TEXT_LENGTH-1);
        var result=extractor.extract("text/plain",(prefix+"😀").getBytes(StandardCharsets.UTF_8));
        assertEquals(prefix,result.text());
        assertTrue(result.truncated());
    }

    @Test void rejectsMalformedUtf8BeyondRetainedPrefix(){
        byte[] bytes=java.util.Arrays.copyOf("x".repeat(ParserResponse.MAX_TEXT_LENGTH)
                .getBytes(StandardCharsets.UTF_8),ParserResponse.MAX_TEXT_LENGTH+1);
        bytes[bytes.length-1]=(byte)0xff;
        assertThrows(IOException.class,()->extractor.extract("text/plain",bytes));
    }
}
