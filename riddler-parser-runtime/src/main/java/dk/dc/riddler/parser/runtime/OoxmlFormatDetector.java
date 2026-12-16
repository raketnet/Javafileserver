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

    @FunctionalInterface
    interface PackageOperation<T>{
        T apply(String format,OPCPackage pack)throws IOException;
    }

    static String detect(byte[] content)throws IOException{
        return withPackage(content,(format,pack)->format);
    }

    static <T> T withPackage(byte[] content,PackageOperation<T> operation)throws IOException{
        ZipExpansionGuard.validate(content);
        OoxmlPackageGuard.configure();
        try(var pack=OPCPackage.open(new ByteArrayInputStream(content))){
            String format=OoxmlPackageGuard.detectFormat(pack);
            OoxmlRelationshipPolicy.validate(pack);
            return operation.apply(format,pack);
        }catch(InvalidFormatException|RuntimeException failure){
            throw new IOException("Invalid OOXML package");
        }
    }
}
