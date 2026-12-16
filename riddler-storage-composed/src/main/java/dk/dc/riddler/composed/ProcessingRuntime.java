package dk.dc.riddler.composed;

import dk.dc.riddler.core.cas.TenantId;
import dk.dc.riddler.postgres.PostgresSharedContentRepository;
import dk.dc.riddler.service.*;
import dk.dc.riddler.service.processing.*;
import dk.dc.riddler.spi.StorageConfiguration;
import dk.dc.riddler.spi.processing.*;
import java.io.IOException;
import java.time.Duration;
import java.util.*;

/** Trusted composition; offline operations never use this policy. */
final class ProcessingRuntime {
    private final ProcessorRegistry registry;
    private final int slots;
    private final long maxBytes;
    private final Duration poll,lease,retry,drain;
    private ProcessingRuntime(ProcessorRegistry registry,int slots,long maxBytes,Duration poll,
                              Duration lease,Duration retry,Duration drain){
        this.registry=registry;this.slots=slots;this.maxBytes=maxBytes;
        this.poll=poll;this.lease=lease;this.retry=retry;this.drain=drain;
    }
    static ProcessingRuntime read(StorageConfiguration c,long uploadMax){
        String list=c.getOrDefault("PROCESSING_PLUGINS","");
        if(list.isBlank()) return disabled();
        var enabled=new LinkedHashMap<String,ProcessorConfiguration>();
        for(String item:list.split(",",-1)){
            String[] parts=item.split(":",-1);
            if(parts.length!=2||!parts[0].matches("[a-z][a-z0-9-]{0,63}"))
                throw new IllegalArgumentException("Invalid processing plugin selection");
            if(enabled.putIfAbsent(parts[0],new ProcessorConfiguration(parts[1],
                    c.prefixed("PROCESSING_PLUGIN_"+parts[0]+"_")))!=null)
                throw new IllegalArgumentException("Duplicate processing selection");
        }
        int slots=Integer.parseInt(c.getOrDefault("PROCESSING_SLOTS_PER_PLUGIN","1"));
        long bytes=Long.parseLong(c.getOrDefault("PROCESSING_MAX_BYTES",Long.toString(uploadMax)));
        if(slots<1||slots>32||enabled.size()>32/slots||bytes<1||bytes>uploadMax)
            throw new IllegalArgumentException("Invalid processing budget");
        return new ProcessingRuntime(ProcessorRegistry.discover(ProcessingRuntime.class.getClassLoader(),enabled),
                slots,bytes,Duration.ofMillis(1000),Duration.ofMinutes(5),Duration.ofSeconds(10),Duration.ofSeconds(30));
    }
    static ProcessingRuntime disabled(){return new ProcessingRuntime(new ProcessorRegistry(List.of(),Map.of()),
            1,1,Duration.ofSeconds(1),Duration.ofMinutes(5),Duration.ofSeconds(10),Duration.ofSeconds(30));}
    Map<String,String> policy(){
        var result=new HashMap<String,String>();
        for(String id:registry.enabledIds())result.put(id,registry.revision(id));
        return Map.copyOf(result);
    }
    ProcessingScheduler scheduler(TenantId tenant,PostgresSharedContentRepository repo,
                                  DeduplicationCoordinator coordinator){
        if(registry.enabledIds().isEmpty())return null;
        var service=new FileService(coordinator,maxBytes);
        var jobs=repo.processingJobs();
        var workers=new ArrayList<ProcessingWorker>();
        for(String id:registry.enabledIds())for(int i=0;i<slots;i++)
            workers.add(new ProcessingWorker(jobs,job->{
                if(!tenant.equals(job.tenant()))throw new IOException("Processing tenant mismatch");
                return service.download(job.fileId());
            },job->registry.open(job.processorId(),job.revision()),tenant,id,registry.revision(id),
                    3,lease,retry,maxBytes));
        return new ProcessingScheduler(workers,poll,drain);
    }
}
