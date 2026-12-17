package dk.dc.riddler.service.security;

import dk.dc.riddler.core.FileStorage;
import dk.dc.riddler.core.processing.*;
import java.io.IOException;
import java.util.*;

/** Authorized, bounded projection; never exposes worker claims or tenant identifiers. */
public final class ProcessingQueryService {
    private final FileStorage storage;
    private final AuthorizationPolicy policy;

    public ProcessingQueryService(FileStorage storage,AuthorizationPolicy policy){
        this.storage=Objects.requireNonNull(storage);
        this.policy=Objects.requireNonNull(policy);
    }

    public record Observation(String engineVersion,String observedAt,String verdict,Map<String,String> attributes){}
    public record JobView(String processorId,String revision,String status,int attempts,
                          String updatedAt,Observation result){}

    public Optional<List<JobView>> list(SecurityContext identity,UUID fileId,int limit,int offset)throws IOException{
        policy.require(identity,Permission.READ);
        if(!(storage instanceof ProcessingReadPort reader)||storage.find(fileId).isEmpty())
            return Optional.empty();
        var views=new ArrayList<JobView>();
        for(var job:reader.listProcessing(identity.tenant(),fileId,Math.clamp(limit,1,16),Math.max(0,offset))){
            if(!job.id().tenant().equals(identity.tenant())||!job.id().fileId().equals(fileId))
                throw new IOException("Processing identity mismatch");
            Observation observation=null;
            if(job.status()==ProcessingStatus.COMPLETED){
                var result=reader.processingResult(job.id());
                if(result.isPresent()){
                    var r=result.get();
                    if(!r.jobId().equals(job.id()))throw new IOException("Processing result identity mismatch");
                    observation=new Observation(r.engineVersion(),r.observedAt().toString(),r.verdict().name(),r.attributes());
                }
            }
            views.add(new JobView(job.id().processorId(),job.id().revision(),job.status().name(),
                    job.attempts(),job.updatedAt().toString(),observation));
            if(views.size()>=16)break;
        }
        // Recheck visibility after reading results; concurrent deletion is not a snapshot.
        return storage.find(fileId).isEmpty()?Optional.empty():Optional.of(List.copyOf(views));
    }
}
