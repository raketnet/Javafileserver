package dk.dc.riddler.composed;

import dk.dc.riddler.core.*;
import dk.dc.riddler.core.cas.CasTelemetry;
import dk.dc.riddler.filesystem.*;
import dk.dc.riddler.postgres.*;
import dk.dc.riddler.s3.*;
import dk.dc.riddler.service.*;
import dk.dc.riddler.spi.*;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.time.Duration;
import java.util.UUID;

/** Experimental remote composition for explicitly provisioned single-host deployments. */
public final class CasS3StorageProvider implements StorageProvider {
    @Override public String id() { return "cas-s3"; }

    private record Settings(CasStorageProvider.Settings cas,S3Backend backend,Duration interval,int batch) {
        static Settings read(StorageConfiguration c) {
            if(!"true".equals(c.getOrDefault("CAS_S3_SINGLE_HOST","false")))
                throw new IllegalArgumentException("CAS-S3 requires explicit dedicated single-host deployment");
            var cas=CasStorageProvider.Settings.read(c);
            if(cas.maxBytes()>5L*1024*1024*1024) throw new IllegalArgumentException("S3 single PUT limit exceeded");
            long interval=Long.parseLong(c.getOrDefault("CAS_S3_RECONCILE_INTERVAL_MS","30000"));
            int batch=Integer.parseInt(c.getOrDefault("CAS_S3_RECONCILE_BATCH_SIZE","10"));
            if(interval<1 || batch<1 || batch>10000) throw new IllegalArgumentException("Invalid remote reconciliation settings");
            return new Settings(cas,new S3Backend(URI.create(c.require("S3_ENDPOINT")),
                    c.getOrDefault("S3_REGION","us-east-1"),c.require("S3_BUCKET"),c.require("S3_PREFIX"),
                    c.require("S3_ACCESS_KEY"),c.require("S3_SECRET_KEY"),
                    "true".equals(c.getOrDefault("S3_ALLOW_HTTP","false"))),Duration.ofMillis(interval),batch);
        }
    }

    public static void initialize(StorageConfiguration configuration) throws IOException {
        var s=Settings.read(configuration);
        var c=s.cas();
        try(var owner=FilesystemStorageOwnership.acquire(c.root());var repo=c.repository()) {
            owner.ensureHeld();
            // Distinct local marker directory prevents accidental opening as local CAS.
            try(var entries=Files.list(c.root())) {
                if(entries.anyMatch(p->!p.getFileName().toString().equals(".riddler-owner.lock")))
                    throw new IOException("CAS-S3 root must be empty before provisioning");
            }
            UUID id=UUID.randomUUID();
            FilesystemCasNamespace.initialize(Files.createDirectory(c.root().resolve("remote-binding")),id);
            s.backend().initialize(id);
            c.namespace().initialize(id,c.tenant());
        }
    }

    @Override public FileStorage open(StorageConfiguration configuration) throws IOException {
        var s=Settings.read(configuration);
        return CasRuntime.open(configuration,s.cas().interval(),s.cas().batch(),telemetry->open(s,telemetry,ProcessingRuntime.read(configuration,s.cas().maxBytes())));
    }

    /** Exclusive offline copy; normal startup resumes recurring reconciliation. */
    static DeduplicationCoordinator openOffline(StorageConfiguration configuration) throws IOException {
        return open(Settings.read(configuration),CasTelemetry.NONE,ProcessingRuntime.disabled()).coordinator();
    }

    private static CasRuntime.Opened open(Settings s,CasTelemetry telemetry,ProcessingRuntime processing) throws IOException {
        var c=s.cas();
        var owner=FilesystemStorageOwnership.acquire(c.root());
        PostgresSharedContentRepository repo=null;
        S3BlobStore blobs=null;
        try {
            UUID id=FilesystemCasNamespace.read(c.root().resolve("remote-binding"));
            repo=new PostgresSharedContentRepository(c.url(),c.user(),c.password(),telemetry,processing.policy());
            c.namespace().verify(id,c.tenant());
            blobs=s.backend().open(id,c.root().resolve("stage"),c.maxBytes(),c.maxConcurrent(),owner);
            var sweep=new RemoteReconciliation(c.tenant(),repo,blobs,owner);
            var coordinator=DeduplicationCoordinator.recoverAndOpen(c.tenant(),repo,blobs,owner,
                    c.maxBytes(),c.maxConcurrent(),c.byteBudget(),telemetry);
            return new CasRuntime.Opened(coordinator,sweep::batch,s.interval(),s.batch(),processing.scheduler(c.tenant(),repo,coordinator),c.tenant(),repo.processingJobs());
        } catch(IOException | RuntimeException | Error failure) {
            close(blobs,failure); close(repo,failure); close(owner,failure);
            throw failure;
        }
    }

    public static void main(String[] args) throws IOException {
        if(args.length!=1 || !"initialize".equals(args[0])) throw new IllegalArgumentException("Expected initialize");
        initialize(new StorageConfiguration(System.getenv()));
    }

    private static void close(AutoCloseable resource,Throwable failure) {
        if(resource!=null) try { resource.close(); } catch(Exception e) { failure.addSuppressed(e); }
    }
}
