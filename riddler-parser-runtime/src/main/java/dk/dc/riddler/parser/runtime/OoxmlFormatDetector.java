package dk.dc.riddler.parser.runtime;

import org.apache.poi.openxml4j.opc.OPCPackage;
import org.apache.poi.openxml4j.exceptions.InvalidFormatException;
import java.io.*;

/** Identifies supported OOXML package types independently of filename metadata. */
final class OoxmlFormatDetector {
    private OoxmlFormatDetector(){}

    static boolean candidate(String mime){
        return mime.equals("application/zip")||mime.equals("application/x-tika-ooxml")
                ||mime.startsWith("application/vnd.openxmlformats-officedocument.");
    }

    static String detect(byte[] content)throws IOException{
        OoxmlPackageGuard.configure();
        try(var pack=OPCPackage.open(new ByteArrayInputStream(content))){
            return OoxmlPackageGuard.detectFormat(pack);
        }catch(InvalidFormatException|RuntimeException failure){
            throw new IOException("Invalid OOXML package");
        }
    }
}
