package dk.dc.riddler.server.http;

import dk.dc.riddler.core.cas.FileCursor;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FileCursorCodecTest {
    @Test void roundTripAndRejectMalformed() {
        var cursor=new FileCursor(Instant.parse("2026-01-01T00:00:00.123456Z"),UUID.randomUUID());
        String token=FileCursorCodec.encode(cursor);
        assertEquals(39,token.length());
        assertEquals(cursor,FileCursorCodec.decode(token));
        assertThrows(IllegalArgumentException.class,()->FileCursorCodec.decode(""));
        assertThrows(IllegalArgumentException.class,()->FileCursorCodec.decode(token+"="));
        assertThrows(IllegalArgumentException.class,()->FileCursorCodec.decode("!".repeat(39)));
        assertThrows(IllegalArgumentException.class,()->FileCursorCodec.decode("A".repeat(39)));
    }
}
