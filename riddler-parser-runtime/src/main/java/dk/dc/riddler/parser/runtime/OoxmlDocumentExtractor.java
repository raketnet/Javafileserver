package dk.dc.riddler.parser.runtime;

import dk.dc.riddler.parser.protocol.ParserResponse;
import org.apache.poi.openxml4j.opc.OPCPackage;
import java.io.IOException;

/** Office-specific extraction from an already validated package.
 * The caller owns the package; extraction may close it through the POI model.
 */
interface OoxmlDocumentExtractor extends DocumentExtractor {
    ParserResponse extractPackage(String mime,OPCPackage pack)throws IOException;

    @Override default ParserResponse extract(String mime,byte[] content)throws IOException{
        if(!supports(mime))throw new IOException("Unsupported extraction format");
        return OoxmlFormatDetector.withPackage(content,(format,pack)->{
            if(!mime.equals(format))throw new IOException("Unexpected OOXML format");
            return extractPackage(format,pack);
        });
    }
}
