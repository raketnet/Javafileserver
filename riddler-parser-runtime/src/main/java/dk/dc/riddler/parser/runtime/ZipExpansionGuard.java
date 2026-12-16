package dk.dc.riddler.parser.runtime;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.HashSet;
import java.util.zip.ZipInputStream;

/** Counts actual decompressed bytes before POI opens an OOXML package. */
final class ZipExpansionGuard {
    static final int MAX_ENTRIES=1000;
    static final long MAX_ENTRY_BYTES=16L*1024*1024;
    static final long MAX_TOTAL_BYTES=64L*1024*1024;

    private ZipExpansionGuard(){}

    static void validate(byte[] content)throws IOException{
        validate(content,MAX_ENTRIES,MAX_ENTRY_BYTES,MAX_TOTAL_BYTES);
    }

    static void validate(byte[] content,int maxEntries,long maxEntry,long maxTotal)throws IOException{
        int expected=ZipDirectoryGuard.validate(content,maxEntries);
        long total=0;
        int count=0;
        var names=new HashSet<String>();
        byte[] buffer=new byte[8192];
        try(var zip=new ZipInputStream(new ByteArrayInputStream(content))){
            java.util.zip.ZipEntry entry;
            while((entry=zip.getNextEntry())!=null){
                if(++count>maxEntries||!names.add(entry.getName()))
                    throw new IOException("Invalid ZIP entries");
                long size=0;
                int read;
                while((read=zip.read(buffer))!=-1){
                    size+=read;
                    total+=read;
                    if(size>maxEntry||total>maxTotal)
                        throw new IOException("ZIP expansion limit exceeded");
                }
                zip.closeEntry();
            }
            if(count!=expected)throw new IOException("Empty ZIP package");
        }catch(IOException|RuntimeException failure){
            throw new IOException("ZIP validation failed");
        }
    }
}
