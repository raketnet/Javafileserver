package dk.dc.riddler.parser.runtime;

import dk.dc.riddler.parser.protocol.ParserResponse;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BoundedTextTest {
    @Test void exactLimitAndOverflow(){
        var text=new BoundedText();
        String full="a".repeat(ParserResponse.MAX_TEXT_LENGTH);
        assertTrue(text.append(full));
        assertFalse(text.result("text/plain").truncated());
        assertFalse(text.append("extra"));
        assertEquals(full,text.result("text/plain").text());
        assertTrue(text.result("text/plain").truncated());
    }

    @Test void handlesSurrogatesAcrossWrites(){
        var text=new BoundedText();
        String prefix="a".repeat(ParserResponse.MAX_TEXT_LENGTH-1);
        text.append(prefix);
        text.write(new char[]{'\ud83d'},0,1);
        text.write(new char[]{'\ude00'},0,1);
        assertEquals(prefix,text.result("text/plain").text());
        assertTrue(text.result("text/plain").truncated());
    }

    @Test void recordsTraversalLimit(){
        var text=new BoundedText();
        text.append("partial");
        text.markTruncated();
        assertTrue(text.result("text/plain").truncated());
    }
}
