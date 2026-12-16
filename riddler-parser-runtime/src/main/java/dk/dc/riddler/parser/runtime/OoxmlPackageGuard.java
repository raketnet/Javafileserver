package dk.dc.riddler.parser.runtime;

import org.apache.poi.openxml4j.opc.OPCPackage;
import org.apache.poi.openxml4j.util.ZipSecureFile;
import java.io.IOException;
import java.util.Locale;

/** Shared experimental package policy; not a substitute for OS containment. */
final class OoxmlPackageGuard {
    private OoxmlPackageGuard(){}

    static void configure(){
        ZipSecureFile.setMinInflateRatio(0.01);
        ZipSecureFile.setMaxEntrySize(16L*1024*1024);
        ZipSecureFile.setMaxFileCount(1000);
    }

    static void validateWord(OPCPackage document)throws IOException{
        try{
            int mainParts=0;
            for(var part:document.getParts()){
                String type=part.getContentType().toLowerCase(Locale.ROOT);
                String name=part.getPartName().getName().toLowerCase(Locale.ROOT);
                if(type.contains("macroenabled")||type.contains("vbaproject")
                        ||name.endsWith("/vbaproject.bin"))
                    throw new IOException("Macro-enabled package unsupported");
                if(type.equals("application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"))
                    mainParts++;
            }
            if(mainParts!=1)throw new IOException("Unsupported Word package");
        }catch(org.apache.poi.openxml4j.exceptions.InvalidFormatException failure){
            throw new IOException("Invalid OOXML package");
        }
    }
}
