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
        ZipSecureFile.setMaxEntrySize(ZipExpansionGuard.MAX_ENTRY_BYTES);
        ZipSecureFile.setMaxFileCount(ZipExpansionGuard.MAX_ENTRIES);
    }

    static void validateWord(OPCPackage document)throws IOException{
        if(!DocxExtractor.MIME.equals(detectFormat(document)))throw new IOException("Unsupported Word package");
    }

    static String detectFormat(OPCPackage document)throws IOException{
        try{
            String format=null;
            for(var part:document.getParts()){
                String type=part.getContentType().toLowerCase(Locale.ROOT);
                String name=part.getPartName().getName().toLowerCase(Locale.ROOT);
                if(type.contains("macroenabled")||type.contains("vbaproject")
                        ||name.endsWith("/vbaproject.bin"))
                    throw new IOException("Macro-enabled package unsupported");
                String candidate=switch(type){
                    case "application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml" -> DocxExtractor.MIME;
                    case "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
                    case "application/vnd.openxmlformats-officedocument.presentationml.presentation.main+xml" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation";
                    default -> null;
                };
                if(candidate!=null){
                    if(format!=null)throw new IOException("Ambiguous OOXML package");
                    format=candidate;
                }
            }
            if(format==null)throw new IOException("Unsupported OOXML package");
            return format;
        }catch(org.apache.poi.openxml4j.exceptions.InvalidFormatException failure){
            throw new IOException("Invalid OOXML package");
        }
    }
}
