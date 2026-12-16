package dk.dc.riddler.integration;

import dk.dc.riddler.composed.CasStorageProvider;
import dk.dc.riddler.composed.CasS3StorageProvider;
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
        String profile=System.getProperty("bench.profile","cas");
        if(!Set.of("cas","cas-s3").contains(profile)) throw new IllegalArgumentException("Invalid benchmark profile");
        boolean remote=profile.equals("cas-s3");
        try(var db=new org.testcontainers.containers.PostgreSQLContainer<>("postgres:17");
            var weed=remote?new org.testcontainers.containers.GenericContainer<>(org.testcontainers.utility.DockerImageName.parse("chrislusf/seaweedfs:4.57"))
                .withCommand("server","-dir=/data","-s3","-ip=localhost","-ip.bind=0.0.0.0")
                .withExposedPorts(8333).waitingFor(org.testcontainers.containers.wait.strategy.Wait.forListeningPort())
                .withStartupTimeout(java.time.Duration.ofMinutes(2)):null) {
            db.start();
            var values=new HashMap<>(Map.of(
                    "STORAGE_PATH",temp.resolve("cas").toString(),"DB_URL",db.getJdbcUrl(),
                    "DB_USER",db.getUsername(),"DB_PASSWORD",db.getPassword(),"CAS_SINGLE_HOST","true",
                    "CAS_TENANT_ID",UUID.randomUUID().toString(),"CAS_GC_INTERVAL_MS","5000"));
            int metricsPort=Integer.getInteger("bench.metrics.port",0);
            values.put("CAS_METRICS_PORT",Integer.toString(metricsPort));
            values.put("CAS_MAX_CONCURRENT_UPLOADS",Integer.toString(Integer.getInteger("bench.admission",32)));
            if(remote) {
                weed.start();
                String endpoint="http://"+weed.getHost()+":"+weed.getMappedPort(8333);
                try(var client=software.amazon.awssdk.services.s3.S3Client.builder()
                        .endpointOverride(java.net.URI.create(endpoint))
                        .region(software.amazon.awssdk.regions.Region.US_EAST_1).forcePathStyle(true)
                        .credentialsProvider(software.amazon.awssdk.auth.credentials.StaticCredentialsProvider.create(
                            software.amazon.awssdk.auth.credentials.AwsBasicCredentials.create("test","test")))
                        .overrideConfiguration(c->c.apiCallTimeout(java.time.Duration.ofSeconds(30))).build()) {
                    client.createBucket(r->r.bucket("riddler-benchmark"));
                }
                values.putAll(Map.of("CAS_S3_SINGLE_HOST","true","S3_ENDPOINT",endpoint,
                        "S3_BUCKET","riddler-benchmark","S3_PREFIX","blobs/","S3_ACCESS_KEY","test",
                        "S3_SECRET_KEY","test","S3_ALLOW_HTTP","true"));
            }
            var config=new StorageConfiguration(values);
            if(remote) CasS3StorageProvider.initialize(config); else CasStorageProvider.initialize(config);
            try(var storage=remote?new CasS3StorageProvider().open(config):new CasStorageProvider().open(config)) {
                // Warm the same runtime; use a different seed for measured payloads.
                UploadBenchmark.run(storage,new UploadBenchmark.Settings(bytes,workers,Math.min(16,operations),duplicates,seed+1));
                if(metricsPort>0) scrape(metricsPort,"benchmark-metrics-before.prom");
                var settings=new UploadBenchmark.Settings(bytes,workers,operations,duplicates,seed);
                var before=ProcessSnapshot.capture();
                var result=UploadBenchmark.run(storage,settings);
                var after=ProcessSnapshot.capture();
                System.out.println("CAS_BENCH_PROFILE "+profile);
                System.out.println("CAS_PROCESS_DELTA "+after.delta(before));
                if(metricsPort>0) scrape(metricsPort,"benchmark-metrics-after.prom");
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
    private static void scrape(int port,String file) throws Exception {
        try(var client=java.net.http.HttpClient.newBuilder()
                .connectTimeout(java.time.Duration.ofSeconds(5)).build()) {
            var request=java.net.http.HttpRequest.newBuilder(
                    java.net.URI.create("http://127.0.0.1:"+port+"/metrics"))
                    .timeout(java.time.Duration.ofSeconds(10)).build();
            var response=client.send(request,java.net.http.HttpResponse.BodyHandlers.ofString());
            assertEquals(200,response.statusCode());
            assertTrue(response.body().contains("riddler_cas_stage_duration_seconds_count"));
            Path output=Path.of("target",file);
            Files.createDirectories(output.getParent());
            Files.writeString(output,response.body());
        }
    }
}
