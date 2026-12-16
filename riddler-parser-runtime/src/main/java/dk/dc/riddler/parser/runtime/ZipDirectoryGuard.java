package dk.dc.riddler.parser.runtime;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.HashSet;

/** Conservative structural checks for ordinary single-disk, non-ZIP64 archives. */
final class ZipDirectoryGuard {
    private ZipDirectoryGuard(){}

    static int validate(byte[] bytes,int maxEntries)throws IOException{
        var b=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        int end=-1;
        for(int p=bytes.length-22;p>=Math.max(0,bytes.length-65557);p--){
            if(b.getInt(p)==0x06054b50 && p+22+u16(b,p+20)==bytes.length){end=p;break;}
        }
        if(end<0)throw invalid();
        int count=u16(b,end+10);
        long size=u32(b,end+12),offset=u32(b,end+16);
        if(u16(b,end+4)!=0||u16(b,end+6)!=0||u16(b,end+8)!=count
                ||count==0||count>maxEntries||count==65535||offset+size!=end)throw invalid();
        int p=(int)offset;
        var localOffsets=new HashSet<Integer>();
        for(int i=0;i<count;i++){
            if(p>end-46||b.getInt(p)!=0x02014b50)throw invalid();
            int flags=u16(b,p+8),method=u16(b,p+10),name=u16(b,p+28);
            long local=u32(b,p+42),compressed=u32(b,p+20),expanded=u32(b,p+24);
            long next=(long)p+46+name+u16(b,p+30)+u16(b,p+32);
            if(next>end||local>offset-30||u16(b,p+34)!=0||name==0
                    ||compressed==0xffffffffL||expanded==0xffffffffL||(flags&1)!=0
                    ||(method!=0&&method!=8)||!localOffsets.add((int)local))throw invalid();
            int l=(int)local;
            if(b.getInt(l)!=0x04034b50||u16(b,l+6)!=flags||u16(b,l+8)!=method
                    ||u16(b,l+26)!=name)throw invalid();
            long data=(long)l+30+name+u16(b,l+28);
            if(data+compressed>offset||!Arrays.equals(bytes,l+30,l+30+name,bytes,p+46,p+46+name))
                throw invalid();
            if((flags&8)==0&&(u32(b,l+14)!=u32(b,p+16)
                    ||u32(b,l+18)!=compressed||u32(b,l+22)!=expanded))throw invalid();
            p=(int)next;
        }
        if(p!=end)throw invalid();
        return count;
    }

    private static int u16(ByteBuffer b,int p){return Short.toUnsignedInt(b.getShort(p));}
    private static long u32(ByteBuffer b,int p){return Integer.toUnsignedLong(b.getInt(p));}
    private static IOException invalid(){return new IOException("Inconsistent ZIP directory");}
}
