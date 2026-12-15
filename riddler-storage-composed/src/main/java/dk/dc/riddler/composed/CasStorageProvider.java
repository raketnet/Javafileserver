package dk.dc.riddler.composed;

import dk.dc.riddler.core.*;
import dk.dc.riddler.core.cas.TenantId;
import dk.dc.riddler.core.cas.CasTelemetry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import io.micrometer.prometheusmetrics.PrometheusConfig;
import dk.dc.riddler.filesystem.*;
import dk.dc.riddler.postgres.*;
import dk.dc.riddler.service.*;
import dk.dc.riddler.spi.*;
import java.io.*;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;

public final class CasStorageProvider implements StorageProvider {
    @Override public String id() { return "cas"; }

    private record Settings(Path root, String url, String user, String password,
                            TenantId tenant, long maxBytes, Duration interval, int batch, int maxConcurrent, long byteBudget) {
        static Settings read(StorageConfiguration c) {
            if (!"true".equals(c.getOrDefault("CAS_SINGLE_HOST","false")))
                throw new IllegalArgumentException("CAS requires explicit single-host acknowledgement");
            long max = Long.parseLong(c.getOrDefault("MAX_UPLOAD_BYTES",Long.toString(UploadPolicy.DEFAULT_MAX_BYTES)));
            new UploadPolicy(max);
            long interval = Long.parseLong(c.getOrDefault("CAS_GC_INTERVAL_MS","5000"));
            int batch = Integer.parseInt(c.getOrDefault("CAS_GC_BATCH_SIZE","100"));
            if (interval < 1 || batch < 1 || batch > 10000) throw new IllegalArgumentException("Invalid CAS GC settings");
            int concurrent=Integer.parseInt(c.getOrDefault("CAS_MAX_CONCURRENT_UPLOADS","32"));
            long budget=Long.parseLong(c.getOrDefault("CAS_UPLOAD_BYTE_BUDGET",
                    Long.toString(max > Long.MAX_VALUE/32 ? Long.MAX_VALUE : max*32)));
            if(concurrent<1 || budget<max) throw new IllegalArgumentException("Invalid CAS admission settings");
            return new Settings(Path.of(c.require("STORAGE_PATH")),c.require("DB_URL"),c.require("DB_USER"),
                    c.require("DB_PASSWORD"),new TenantId(UUID.fromString(c.require("CAS_TENANT_ID"))),
                    max,Duration.ofMillis(interval),batch,concurrent,budget);
        }
        PostgresSharedContentRepository repository() { return new PostgresSharedContentRepository(url,user,password); }
        PostgresCasNamespace namespace() { return new PostgresCasNamespace(url,user,password); }
        @Override public String toString() { return "Settings[redacted]"; }
    }

    public static void initialize(StorageConfiguration configuration) throws IOException {
        var s = Settings.read(configuration);
        try (var owner = FilesystemStorageOwnership.acquire(s.root()); var repo = s.repository()) {
            owner.ensureHeld();
            UUID id = UUID.randomUUID();
            FilesystemCasNamespace.initialize(s.root(),id);
            s.namespace().initialize(id,s.tenant());
        }
    }

    @Override public FileStorage open(StorageConfiguration configuration) throws IOException {
        var s = Settings.read(configuration);
        int metricsPort=Integer.parseInt(configuration.getOrDefault("CAS_METRICS_PORT","0"));
        if(metricsPort<0 || metricsPort>65535) throw new IllegalArgumentException("Invalid CAS metrics port");
        MeterRegistry registry=metricsPort==0?new SimpleMeterRegistry():new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
        DeduplicationCoordinator coordinator;
        try { coordinator=openOffline(configuration,CasMetrics.telemetry(registry)); }
        catch (IOException | RuntimeException | Error failure) { close(registry::close,failure); throw failure; }
        GarbageCollector collector = null;
        CasMetrics metrics = null;
        MetricsEndpoint endpoint=null;
        try {
            metrics = new CasMetrics(coordinator,registry);
            var instrumentation = metrics;
            collector = new GarbageCollector(n -> instrumentation.cleanup(n),s.interval(),s.batch());
            if(registry instanceof PrometheusMeterRegistry prometheus)
                endpoint=MetricsEndpoint.start(metricsPort,prometheus::scrape);
            collector.start();
            return new ManagedStorage(coordinator,collector,metrics,endpoint);
        } catch (IOException | RuntimeException | Error failure) {
            close(endpoint,failure);
            if (collector != null) {
                try { collector.close(); } catch (Exception e) { failure.addSuppressed(e); throw failure; }
            }
            close(coordinator,failure);
            close(registry::close,failure);
            throw failure;
        }
    }

    /** Exclusive offline access without a maintenance worker. */
    static DeduplicationCoordinator openOffline(StorageConfiguration configuration) throws IOException {
        return openOffline(configuration,CasTelemetry.NONE);
    }

    private static DeduplicationCoordinator openOffline(StorageConfiguration configuration,CasTelemetry telemetry) throws IOException {
        var s = Settings.read(configuration);
        var owner = FilesystemStorageOwnership.acquire(s.root());
        PostgresSharedContentRepository repo = null;
        FilesystemBlobStore blobs = null;
        try {
            UUID id = FilesystemCasNamespace.read(s.root());
            repo = new PostgresSharedContentRepository(s.url(),s.user(),s.password(),telemetry);
            s.namespace().verify(id,s.tenant());
            blobs = new FilesystemBlobStore(s.root(),s.maxBytes());
            blobs.recoverStaging();
            return DeduplicationCoordinator.recoverAndOpen(s.tenant(),repo,blobs,owner,s.maxBytes(),s.maxConcurrent(),s.byteBudget(),telemetry);
        } catch (IOException | RuntimeException | Error failure) {
            close(blobs,failure); close(repo,failure); close(owner,failure);
            throw failure;
        }
    }

    private static void close(AutoCloseable resource,Throwable failure) {
        if (resource != null) try { resource.close(); } catch (Exception e) { failure.addSuppressed(e); }
    }

    private record ManagedStorage(DeduplicationCoordinator coordinator, GarbageCollector collector, CasMetrics metrics, MetricsEndpoint endpoint)
            implements FileStorage {
        @Override public FileRecord save(String n,String t,InputStream in) throws IOException { return metrics.upload(n,t,in); }
        @Override public Optional<FileRecord> find(UUID id) throws IOException { return coordinator.find(id); }
        @Override public List<FileRecord> list(int limit,int offset) throws IOException { return coordinator.list(limit,offset); }
        @Override public InputStream open(UUID id) throws IOException { return metrics.download(id); }
        @Override public boolean delete(UUID id) throws IOException { return coordinator.delete(id); }
        @Override public void close() throws IOException { if(endpoint!=null) endpoint.close(); collector.close(); coordinator.drainAndClose(Duration.ofSeconds(30)); metrics.close(); }
    }

    public static void main(String[] args) throws IOException {
        if (args.length != 1 || !"initialize".equals(args[0])) throw new IllegalArgumentException("Expected initialize");
        initialize(new StorageConfiguration(System.getenv()));
    }
}
