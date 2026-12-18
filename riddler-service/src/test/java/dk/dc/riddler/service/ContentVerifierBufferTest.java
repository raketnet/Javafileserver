package dk.dc.riddler.service;

import java.io.*;
import java.util.*;
import java.nio.file.*;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import static org.junit.jupiter.api.Assertions.*;

/** Isolate the byte comparison loop, not disk or network throughput. */
@EnabledIfSystemProperty(named="riddler.compare.buffers",matches="true")
class ContentVerifierBufferTest {
    @TempDir Path temp;

    @Test void compareBufferSizes() throws Exception {
        byte[] payload=new byte[10*1024*1024];
        new Random(42).nextBytes(payload);
        byte[] other=payload.clone();
        Path firstFile=Files.write(temp.resolve("first.bin"),payload);
        Path secondFile=Files.write(temp.resolve("second.bin"),other);
        var sizes=new ArrayList<>(List.of(8192,32768,65536,262144));
        var bean=(com.sun.management.ThreadMXBean)java.lang.management.ManagementFactory.getThreadMXBean();
        assertTrue(bean.isThreadAllocatedMemorySupported());
        bean.setThreadAllocatedMemoryEnabled(true);
        long thread=Thread.currentThread().threadId();
        for(String profile:List.of("memory","filesystem")) {
        for(int trial=1;trial<=3;trial++) {
            Collections.shuffle(sizes,new Random(42L+trial));
            for(int size:sizes) {
                for(int i=0;i<20;i++) assertTrue(compare(profile,payload,other,firstFile,secondFile,size));
                long[] samples=new long[100];
                long allocated=bean.getThreadAllocatedBytes(thread);
                for(int i=0;i<samples.length;i++) {
                    long start=System.nanoTime();
                    boolean result=compare(profile,payload,other,firstFile,secondFile,size);
                    samples[i]=System.nanoTime()-start;
                    if(!result)throw new AssertionError("Unexpected mismatch");
                }
                long bytes=bean.getThreadAllocatedBytes(thread)-allocated;
                Arrays.sort(samples);
                System.out.printf(Locale.ROOT,"COMPARE_BUFFER,%s,%d,%d,%.6f,%.6f,%.6f,%d%n",
                    profile,trial,size,samples[49]/1e6,samples[94]/1e6,samples[98]/1e6,bytes/100);
                byte[] different=payload.clone();
                different[different.length-1]^=1;
                assertFalse(equal(payload,different,size));
                assertFalse(equal(payload,Arrays.copyOf(payload,payload.length-1),size));
            }
        }
    }

    }

    private static boolean compare(String profile,byte[] left,byte[] right,
            Path firstFile,Path secondFile,int size) throws IOException {
        if(profile.equals("memory"))return equal(left,right,size);
        try(var first=Files.newInputStream(firstFile);var second=Files.newInputStream(secondFile)) {
            return equalStreams(first,second,size);
        }
    }

    private static boolean equal(byte[] left,byte[] right,int size) throws IOException {
        // Mirrors the production readNBytes / Arrays.equals loop.
        // Separate input arrays avoid comparing a buffer with itself.
        try(var first=new ByteArrayInputStream(left);var second=new ByteArrayInputStream(right)) {
            return equalStreams(first,second,size);
        }
    }

    private static boolean equalStreams(InputStream first,InputStream second,int size) throws IOException {
            byte[] a=new byte[size],b=new byte[size];
            while(true) {
                int n=first.readNBytes(a,0,a.length);
                int m=second.readNBytes(b,0,b.length);
                if(n!=m || !Arrays.equals(a,0,n,b,0,m))return false;
                if(n==0)return true;
            }
    }
}
