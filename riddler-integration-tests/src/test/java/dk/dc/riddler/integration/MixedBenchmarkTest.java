package dk.dc.riddler.integration;

import dk.dc.riddler.composed.CasStorageProvider;
import dk.dc.riddler.core.*;
import dk.dc.riddler.filesystem.FilesystemStorage;
import dk.dc.riddler.spi.StorageConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

class MixedBenchmarkTest {
    @TempDir Path temp;
    record Sample(String operation,long nanos) {}

    @Test void smoke() throws Exception {
        try(var storage=new FilesystemStorage(temp.resolve("smoke"))) {
            run(storage,4096,4,20,20);
        }
    }

    @Test void casMixed() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(Boolean.getBoolean("riddler.mixed"));
        try(var db=new org.testcontainers.containers.PostgreSQLContainer<>("postgres:17")) {
            db.start();
            var config=new StorageConfiguration(Map.of(
                    "STORAGE_PATH",temp.resolve("cas").toString(),"DB_URL",db.getJdbcUrl(),
                    "DB_USER",db.getUsername(),"DB_PASSWORD",db.getPassword(),"CAS_SINGLE_HOST","true",
                    "CAS_TENANT_ID",UUID.randomUUID().toString(),"CAS_GC_INTERVAL_MS","100",
                    "CAS_MAX_CONCURRENT_UPLOADS","16"));
            CasStorageProvider.initialize(config);
            try(var storage=new CasStorageProvider().open(config)) {
                run(storage,Integer.getInteger("mixed.bytes",1048576),
                    Integer.getInteger("mixed.workers",8),Integer.getInteger("mixed.operations",1000),
                    Integer.getInteger("mixed.writePercent",20));
            }
        }
    }

    private void run(FileStorage storage,int bytes,int workers,int operations,int writePercent) throws Exception {
        if(bytes<16 || bytes>10485760 || workers<1 || workers>16 || operations<20 ||
                operations>10000 || writePercent<0 || writePercent>50)
            throw new IllegalArgumentException("Invalid mixed workload");
        byte[] payload=new byte[bytes];
        new Random(42).nextBytes(payload);
        var expected=storage.save("stable","application/octet-stream",new ByteArrayInputStream(payload));
        var samples=new Sample[operations];
        var next=new java.util.concurrent.atomic.AtomicInteger();
        var ready=new CountDownLatch(workers);
        var start=new CountDownLatch(1);
        long elapsed;
        try(var executor=Executors.newFixedThreadPool(workers)) {
            var futures=new ArrayList<Future<?>>();
            for(int w=0;w<workers;w++) futures.add(executor.submit(()->{
                ready.countDown();
                start.await();
                for(int i;(i=next.getAndIncrement())<operations;) {
                    int slot=i%100;
                    String operation;
                    long begin=System.nanoTime();
                    if(slot<writePercent) {
                        operation="save_delete";
                        var record=storage.save("mixed-"+i,"application/octet-stream",new ByteArrayInputStream(payload));
                        assertEquals(expected.checksum(),record.checksum());
                        assertTrue(storage.delete(record.id()));
                    } else if(slot<writePercent+(100-writePercent)/2) {
                        operation="download";
                        try(var input=storage.open(expected.id())) {
                            assertArrayEquals(payload,input.readAllBytes());
                        }
                    } else {
                        operation="find";
                        assertEquals(expected,storage.find(expected.id()).orElseThrow());
                    }
                    samples[i]=new Sample(operation,System.nanoTime()-begin);
                }
                return null;
            }));
            if(!ready.await(30,TimeUnit.SECONDS)) {
                start.countDown();
                throw new IllegalStateException("Workers failed to start");
            }
            long begin=System.nanoTime();
            start.countDown();
            for(var future:futures) future.get();
            elapsed=System.nanoTime()-begin;
        }
        assertEquals(expected,storage.find(expected.id()).orElseThrow());
        assertEquals(1,storage.list(10,0).size());
        Path output=Path.of("target","mixed-benchmark.csv");
        Files.createDirectories(output.getParent());
        try(var writer=Files.newBufferedWriter(output)) {
            writer.write("operation,nanos\n");
            for(var s:samples) writer.write(s.operation()+","+s.nanos()+"\n");
        }
        for(var kind:List.of("save_delete","download","find")) {
            long[] times=Arrays.stream(samples).filter(s->s.operation().equals(kind)).mapToLong(Sample::nanos).sorted().toArray();
            if(times.length>0) System.out.printf(Locale.ROOT,
                    "CAS_MIXED bytes=%d workers=%d writePercent=%d operation=%s count=%d req/s=%.2f p50=%.3f p95=%.3f p99=%.3f ms%n",
                    bytes,workers,writePercent,kind,times.length,times.length*1e9/elapsed,
                    percentile(times,.5),percentile(times,.95),percentile(times,.99));
        }
    }

    private static double percentile(long[] values,double p) {
        return values[(int)Math.ceil(values.length*p)-1]/1e6;
    }
}
