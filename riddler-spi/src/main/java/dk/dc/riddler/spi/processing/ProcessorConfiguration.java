package dk.dc.riddler.spi.processing;

import java.util.Map;
import java.util.Objects;

/** Immutable trusted configuration for one processor; may contain credentials. */
public record ProcessorConfiguration(String revision, Map<String,String> values) {
    public ProcessorConfiguration {
        if(revision==null || !revision.matches("[A-Za-z0-9._-]{1,128}"))
            throw new IllegalArgumentException("Invalid processing revision");
        values=Map.copyOf(values);
    }

    public String require(String key) {
        String value=values.get(Objects.requireNonNull(key));
        if(value==null || value.isBlank()) throw new IllegalArgumentException("Missing processor configuration");
        return value;
    }

    @Override public String toString(){return "ProcessorConfiguration[redacted]";}
}
