package dk.dc.riddler.spi.processing;

import dk.dc.riddler.core.processing.ContentProcessor;
import java.io.IOException;
import java.util.*;

/** Immutable registry of trusted factories, with explicit enablement at composition. */
public final class ProcessorRegistry {
    private final Map<String,ProcessorProvider> providers;
    private final Map<String,ProcessorConfiguration> enabled;

    public ProcessorRegistry(Iterable<? extends ProcessorProvider> discovered,
                             Map<String,ProcessorConfiguration> enabled) {
        var entries=new LinkedHashMap<String,ProcessorProvider>();
        for(var provider:discovered) {
            Objects.requireNonNull(provider,"provider");
            String id=provider.id();
            if(id==null || !id.matches("[a-z][a-z0-9-]{0,63}"))
                throw new IllegalArgumentException("Invalid processor provider ID");
            if(entries.putIfAbsent(id,provider)!=null)
                throw new IllegalArgumentException("Duplicate processor provider: "+id);
        }
        this.enabled=Map.copyOf(enabled);
        for(String id:this.enabled.keySet()) {
            if(!entries.containsKey(id)) throw new IllegalArgumentException("Unknown enabled processor");
            entries.get(id).validateConfiguration(this.enabled.get(id));
        }
        this.providers=Map.copyOf(entries);
    }

    public static ProcessorRegistry discover(ClassLoader loader,Map<String,ProcessorConfiguration> enabled) {
        return new ProcessorRegistry(ServiceLoader.load(ProcessorProvider.class,loader),enabled);
    }

    public Set<String> discoveredIds(){return providers.keySet();}
    public Set<String> enabledIds(){return enabled.keySet();}

    public String revision(String id){return configuration(id).revision();}

    public ContentProcessor open(String id,String revision) throws IOException {
        var configuration=configuration(id);
        if(!configuration.revision().equals(revision))
            throw new IllegalArgumentException("Processor revision mismatch");
        return Objects.requireNonNull(providers.get(id).open(configuration),"processor");
    }

    private ProcessorConfiguration configuration(String id) {
        var configuration=enabled.get(id);
        if(configuration==null) throw new IllegalArgumentException("Processor not enabled");
        return configuration;
    }
}
