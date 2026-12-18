package dk.dc.riddler.composed;

import dk.dc.riddler.core.*;
import dk.dc.riddler.core.cas.CasTelemetry;
import dk.dc.riddler.core.cas.TenantId;
import dk.dc.riddler.core.processing.*;
import dk.dc.riddler.service.*;
import dk.dc.riddler.service.processing.ProcessingScheduler;
import dk.dc.riddler.spi.StorageConfiguration;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.jvm.JvmGcMetrics;
import io.micrometer.core.instrument.binder.jvm.JvmMemoryMetrics;
import io.micrometer.core.instrument.binder.jvm.JvmThreadMetrics;
import io.micrometer.core.instrument.binder.system.ProcessorMetrics;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.prometheusmetrics.*;
import java.io.*;
import java.time.Duration;
import java.util.*;

/** Shared runtime lifecycle; provider-specific provisioning stays outside. */
final class CasRuntime {
    private CasRuntime() {}
    @FunctionalInterface interface Opener {
        Opened open(CasTelemetry telemetry) throws IOException;
    }
    record Opened(DeduplicationCoordinator coordinator,GarbageCollector.CleanupTask reconciliation,
                  Duration reconciliationInterval,int reconciliationBatch,ProcessingScheduler processing, TenantId tenant, ProcessingJobRepository jobs) {
        Opened(DeduplicationCoordinator coordinator) { this(coordinator,null,null,0,null,null,null); }
    }

    static FileStorage open(StorageConfiguration configuration,Duration interval,int batch,Opener opener) throws IOException {
        int metricsPort=Integer.parseInt(configuration.getOrDefault("CAS_METRICS_PORT","0"));
        if(metricsPort<0 || metricsPort>65535) throw new IllegalArgumentException("Invalid CAS metrics port");
        MeterRegistry registry=metricsPort==0?new SimpleMeterRegistry():new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
        Opened opened;
        try { opened=opener.open(CasMetrics.telemetry(registry)); }
        catch (IOException | RuntimeException | Error failure) { close(registry::close,failure); throw failure; }
        var coordinator=opened.coordinator();
        GarbageCollector collector = null;
        GarbageCollector reconciliation = null;
        CasMetrics metrics = null;
        MetricsEndpoint endpoint=null;
        JvmGcMetrics gcMetrics=null;
        HttpTelemetry httpTelemetry=HttpTelemetry.NONE;
        try {
            metrics = new CasMetrics(coordinator,registry);
            var instrumentation = metrics;
            collector = new GarbageCollector(n -> instrumentation.cleanup(n),interval,batch);
            if(registry instanceof PrometheusMeterRegistry prometheus) {
                gcMetrics=new JvmGcMetrics();
                bindJvmMetrics(registry,gcMetrics);
                httpTelemetry=new HttpMetrics(registry);
                endpoint=MetricsEndpoint.start(metricsPort,prometheus::scrape);
            }
            if(opened.reconciliation()!=null) {
                reconciliation=new GarbageCollector(ReconciliationMetrics.instrument(registry,opened.reconciliation()),opened.reconciliationInterval(),opened.reconciliationBatch());
                reconciliation.start();
            }
            collector.start();
            if(opened.processing()!=null) opened.processing().start(new ProcessingMetrics(registry));
            return new ManagedStorage(coordinator,collector,reconciliation,metrics,endpoint,gcMetrics,httpTelemetry,opened.processing(),opened.tenant(),opened.jobs());
        } catch (IOException | RuntimeException | Error failure) {
            close(endpoint,failure);
            close(gcMetrics,failure);
            try { stopWorkers(opened.processing(),collector,reconciliation); }
            catch(IOException e) { failure.addSuppressed(e); throw failure; }
            close(coordinator,failure);
            close(registry::close,failure);
            throw failure;
        }
    }


    static void bindJvmMetrics(MeterRegistry registry, JvmGcMetrics gcMetrics) {
        new JvmMemoryMetrics().bindTo(registry);
        new JvmThreadMetrics().bindTo(registry);
        new ProcessorMetrics().bindTo(registry);
        gcMetrics.bindTo(registry);
    }

    /** Attempt all stops even if one fails; never close shared resources on failure. */
    static void stopWorkers(AutoCloseable... workers) throws IOException {
        IOException failure=null;
        for(var worker:workers) {
            if(worker==null) continue;
            try { worker.close(); }
            catch(Exception e) {
                if(failure==null) failure=new IOException("CAS maintenance shutdown failed; ownership retained",e);
                else failure.addSuppressed(e);
            }
        }
        if(failure!=null) throw failure;
    }

    private static void close(AutoCloseable resource,Throwable failure) {
        if(resource!=null) try { resource.close(); } catch(Exception e) { failure.addSuppressed(e); }
    }

    private record ManagedStorage(DeduplicationCoordinator coordinator, GarbageCollector collector, GarbageCollector reconciliation, CasMetrics metrics, MetricsEndpoint endpoint, JvmGcMetrics gcMetrics, HttpTelemetry httpTelemetry, ProcessingScheduler processing, TenantId tenant, ProcessingJobRepository jobs)
            implements FileStorage, ProcessingReadPort, FilePageReader, HttpTelemetrySource {
        @Override public List<ProcessingJob> listProcessing(TenantId requested,UUID id,int limit,int offset)throws IOException {
            if(!requested.equals(tenant)||jobs==null)return List.of();
            return jobs.list(tenant,id,limit,offset);
        }
        @Override public Optional<ProcessingResult> processingResult(ProcessingJobId id)throws IOException {
            if(!id.tenant().equals(tenant)||jobs==null)return Optional.empty();
            return jobs.result(id);
        }
        @Override public FileRecord save(String n,String t,InputStream in) throws IOException { return metrics.upload(n,t,in); }
        @Override public Optional<FileRecord> find(UUID id) throws IOException { return coordinator.find(id); }
        @Override public List<FileRecord> list(int limit,int offset) throws IOException { return coordinator.list(limit,offset); }
        @Override public boolean supportsFilePages() { return coordinator.supportsFilePages(); }
        @Override public List<FileRecord> listAfter(dk.dc.riddler.core.cas.FileCursor after,int limit) throws IOException {
            return coordinator.listAfter(after,limit);
        }
        @Override public InputStream open(UUID id) throws IOException { return metrics.download(id); }
        @Override public boolean delete(UUID id) throws IOException { return coordinator.delete(id); }
        @Override public void close() throws IOException { if(endpoint!=null) endpoint.close(); if(gcMetrics!=null) gcMetrics.close(); stopWorkers(processing,collector,reconciliation); coordinator.drainAndClose(Duration.ofSeconds(30)); metrics.close(); }
    }


}
