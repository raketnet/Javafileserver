package dk.dc.riddler.parser.runtime;

import dk.dc.riddler.parser.protocol.ParserResponse;
import java.io.IOException;

/** Internal format-specific extraction contract. Input has already been bounded. */
interface DocumentExtractor {
    boolean supports(String mime);
    ParserResponse extract(String mime,byte[] content)throws IOException;
}
