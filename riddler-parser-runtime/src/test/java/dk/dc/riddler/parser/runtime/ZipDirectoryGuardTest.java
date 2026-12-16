package dk.dc.riddler.parser.runtime;

import java.io.*;
import java.util.zip.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ZipDirectoryGuardTest {
    private static byte[] archive()throws IOException{
        var out=new ByteArrayOutputStream();
        try(var zip=new ZipOutputStream(out)){
            zip.putNextEntry(new ZipEntry("sample"));
            zip.write(new byte[]{1,2,3});
            zip.closeEntry();
        }
        return out.toByteArray();
    }

    private static int directory(byte[] bytes){
        for(int i=0;i<bytes.length-46;i++)
            if(bytes[i]==0x50&&bytes[i+1]==0x4b&&bytes[i+2]==1&&bytes[i+3]==2)return i;
        throw new AssertionError("Missing directory");
    }

    @Test void acceptsOrdinaryArchive()throws IOException{
        assertEquals(1,ZipDirectoryGuard.validate(archive(),1000));
    }

    @Test void rejectsDifferentDirectoryName()throws IOException{
        byte[] bytes=archive();
        bytes[directory(bytes)+46]='X';
        assertThrows(IOException.class,()->ZipExpansionGuard.validate(bytes));
    }

    @Test void rejectsDifferentCompressionMethod()throws IOException{
        byte[] bytes=archive();
        bytes[directory(bytes)+10]=0;
        assertThrows(IOException.class,()->ZipExpansionGuard.validate(bytes));
    }

    @Test void rejectsMissingDirectory()throws IOException{
        byte[] bytes=archive();
        byte[] truncated=java.util.Arrays.copyOf(bytes,directory(bytes));
        assertThrows(IOException.class,()->ZipExpansionGuard.validate(truncated));
    }
}
