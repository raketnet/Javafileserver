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

    @Test void rejectsDescriptorMismatch()throws IOException{
        byte[] bytes=archive();
        int descriptor=directory(bytes)-16;
        bytes[descriptor+4]^=1;
        assertThrows(IOException.class,()->ZipExpansionGuard.validate(bytes));
    }

    @Test void rejectsUnreferencedBytesBeforeDirectory()throws IOException{
        byte[] bytes=archive();
        int central=directory(bytes);
        byte[] changed=new byte[bytes.length+1];
        System.arraycopy(bytes,0,changed,0,central);
        System.arraycopy(bytes,central,changed,central+1,bytes.length-central);
        java.nio.ByteBuffer.wrap(changed).order(java.nio.ByteOrder.LITTLE_ENDIAN)
                .putInt(changed.length-22+16,central+1);
        assertThrows(IOException.class,()->ZipExpansionGuard.validate(changed));
    }

    @Test void rejectsMissingDirectory()throws IOException{
        byte[] bytes=archive();
        byte[] truncated=java.util.Arrays.copyOf(bytes,directory(bytes));
        assertThrows(IOException.class,()->ZipExpansionGuard.validate(truncated));
    }
}
