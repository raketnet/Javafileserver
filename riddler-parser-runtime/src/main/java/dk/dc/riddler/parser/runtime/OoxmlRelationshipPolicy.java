package dk.dc.riddler.parser.runtime;

import org.apache.poi.openxml4j.opc.OPCPackage;
import org.apache.poi.openxml4j.opc.PackageRelationshipCollection;
import org.apache.poi.openxml4j.opc.TargetMode;
import org.apache.poi.openxml4j.exceptions.InvalidFormatException;
import java.io.IOException;
import java.util.Locale;

/** Conservative experimental policy: no external relationships or embedded active objects. */
final class OoxmlRelationshipPolicy {
    private OoxmlRelationshipPolicy(){}

    static void validate(OPCPackage pack)throws IOException{
        try{
            validateRelationships(pack.getRelationships());
            for(var part:pack.getParts()){
                String name=part.getPartName().getName().toLowerCase(Locale.ROOT);
                String type=part.getContentType().toLowerCase(Locale.ROOT);
                if(name.contains("/embeddings/")||name.contains("/activex/")
                        ||type.contains("oleobject")||type.contains("activex"))
                    throw new IOException("Embedded active content unsupported");
                if(!part.isRelationshipPart())validateRelationships(part.getRelationships());
            }
        }catch(InvalidFormatException|RuntimeException failure){
            throw new IOException("Invalid OOXML relationships");
        }
    }

    private static void validateRelationships(PackageRelationshipCollection relationships)throws IOException{
        for(var relationship:relationships){
            if(relationship.getTargetMode()==TargetMode.EXTERNAL)
                throw new IOException("External OOXML relationship unsupported");
            String type=relationship.getRelationshipType().toLowerCase(Locale.ROOT);
            if(type.endsWith("/oleobject")||type.endsWith("/package")
                    ||type.endsWith("/control")||type.endsWith("/externallink"))
                throw new IOException("Active OOXML relationship unsupported");
        }
    }
}
