package dk.dc.riddler.processing.clamav;

import dk.dc.riddler.core.processing.ProcessingResult.Verdict;
import java.io.*;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ClamavProcessorTest {
    private static Verdict reply(String value)throws IOException{
        return ClamavProcessor.readVerdict(new ByteArrayInputStream(value.getBytes(StandardCharsets.US_ASCII)));
    }
    @Test void acceptsOnlyRecognizedVerdicts()throws IOException{
        assertEquals(Verdict.CLEAN,reply("stream: OK\0"));
        assertEquals(Verdict.INFECTED,reply("stream: Eicar-Test-Signature FOUND\0"));
        assertThrows(IOException.class,()->reply("stream: OK"));
        assertThrows(IOException.class,()->reply("stream: size limit exceeded ERROR\0"));
        assertThrows(IOException.class,()->reply("other: OK\0"));
        assertThrows(IOException.class,()->reply("x".repeat(4096)+"\0"));
    }
}
