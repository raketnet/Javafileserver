package dk.dc.riddler.core.processing;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;

/** Bounded processor observation. Not a file visibility or quarantine decision. */
public record ProcessingResult(ProcessingJobId jobId, String engineVersion, Instant observedAt,
                               Verdict verdict, Map<String,String> attributes) {
    public enum Verdict { NOT_APPLICABLE, CLEAN, INFECTED, INCONCLUSIVE }

    public ProcessingResult {
        Objects.requireNonNull(jobId,"jobId");
        Objects.requireNonNull(observedAt,"observedAt");
        Objects.requireNonNull(verdict,"verdict");
        if(engineVersion==null || engineVersion.isBlank() || engineVersion.length()>256)
            throw new IllegalArgumentException("Invalid engine version");
        attributes=Map.copyOf(attributes);
        if(attributes.size()>64) throw new IllegalArgumentException("Too many result attributes");
        int total=0;
        for(var entry:attributes.entrySet()) {
            if(entry.getKey().isBlank() || entry.getKey().length()>128 || entry.getValue().length()>4096)
                throw new IllegalArgumentException("Invalid result attribute");
            total+=entry.getKey().length()+entry.getValue().length();
            if(total>16384) throw new IllegalArgumentException("Result too large");
        }
    }

    /** Diagnostic representation intentionally excludes extracted content. */
    @Override public String toString(){return "ProcessingResult[redacted]";}
}
