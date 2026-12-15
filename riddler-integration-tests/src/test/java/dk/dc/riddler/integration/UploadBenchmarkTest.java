package dk.dc.riddler.integration;

import dk.dc.riddler.composed.CasStorageProvider;
import dk.dc.riddler.filesystem.FilesystemStorage;
import dk.dc.riddler.spi.StorageConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class UploadBenchmarkTest {
    @TempDir Path temp;

    @Test void harnessSmoke() throws Exception {
        try(var storage=new FilesystemStorage(temp.resolve("smoke"))) {
            var result=UploadBenchmark.run(storage,new UploadBenchmark.Settings(4096,2,8,50,42));
            assertEquals(8,result.successes());
            assertEquals(8,result.samples().size());
            assertEquals(8,storage.list(20,0).size());
            assertTrue(result.requestsPerSecond()>0);
        }
    }

    @Test void optInCasBaseline() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(Boolean.getBoolean("riddler.benchmark"));
        int bytes=Integer.getInteger("bench.bytes",4096);
        int workers=Integer.getInteger("bench.workers",4);
        int operations=Integer.getInteger("bench.operations",100);
        int duplicates=Integer.getInteger("bench.duplicates",50);
        long seed=Long.getLong("bench.seed",42L);
        try(var db=new org.testcontainers.containers.PostgreSQLContainer<>("postgres:17")) {
            db.start();
            var config=new StorageConfiguration(Map.of(
                    "STORAGE_PATH",temp.resolve("cas").toString(),"DB_URL",db.getJdbcUrl(),
                    "DB_USER",db.getUsername(),"DB_PASSWORD",db.getPassword(),"CAS_SINGLE_HOST","true",
                    "CAS_TENANT_ID",UUID.randomUUID().toString(),"CAS_GC_INTERVAL_MS","5000"));
            CasStorageProvider.initialize(config);
            try(var storage=new CasStorageProvider().open(config)) {
                // Warm the same runtime; use a different seed for measured payloads.
                UploadBenchmark.run(storage,new UploadBenchmark.Settings(bytes,workers,Math.min(16,operations),duplicates,seed+1));
                var settings=new UploadBenchmark.Settings(bytes,workers,operations,duplicates,seed);
                var result=UploadBenchmark.run(storage,settings);
                Path output=Path.of("target","benchmark-upload.csv");
                Files.createDirectories(output.getParent());
                try(var writer=Files.newBufferedWriter(output)) {
                    writer.write("index,nanos,duplicate,success\n");
                    for(var sample:result.samples())
                        writer.write(sample.index()+","+sample.nanos()+","+sample.duplicate()+","+sample.success()+"\n");
                }
                System.out.printf(Locale.ROOT,
                        "closed-loop CAS %s java=%s cpus=%d maxHeap=%d elapsedNs=%d successes=%d req/s=%.2f MiB/s=%.2f p50=%.3f p95=%.3f p99=%.3f ms%n",
                        settings,System.getProperty("java.version"),Runtime.getRuntime().availableProcessors(),
                        Runtime.getRuntime().maxMemory(),result.elapsedNanos(),result.successes(),
                        result.requestsPerSecond(),result.mibPerSecond(),result.percentile(.5),
                        result.percentile(.95),result.percentile(.99));
                assertEquals(operations,result.successes());
            }
        }
    }
}
