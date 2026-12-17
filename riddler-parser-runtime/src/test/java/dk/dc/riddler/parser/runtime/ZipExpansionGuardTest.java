package dk.dc.riddler.parser.runtime;

import java.io.*;
import java.util.zip.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ZipExpansionGuardTest {
    private static byte[] zip(int... sizes)throws IOException{
        var output=new ByteArrayOutputStream();
        try(var zip=new ZipOutputStream(output)){
            for(int i=0;i<sizes.length;i++){
                zip.putNextEntry(new ZipEntry("entry"+i));
                zip.write(new byte[sizes[i]]);
                zip.closeEntry();
            }
        }
        return output.toByteArray();
    }

    @Test void acceptsExactLimits()throws IOException{
        assertDoesNotThrow(()->ZipExpansionGuard.validate(zip(8,8),2,8,16));
    }

    @Test void rejectsAggregateExpansion()throws IOException{
        assertThrows(IOException.class,()->ZipExpansionGuard.validate(zip(8,8,8),3,8,16));
    }

    @Test void rejectsEntrySizeAndCount(){
        assertThrows(IOException.class,()->ZipExpansionGuard.validate(zip(9),2,8,16));
        assertThrows(IOException.class,()->ZipExpansionGuard.validate(zip(1,1,1),2,8,16));
    }

    @Test void rejectsNonZip(){
        assertThrows(IOException.class,()->ZipExpansionGuard.validate(new byte[]{1,2,3}));
    }
}
