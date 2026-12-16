package dk.dc.riddler.spi;

import java.util.Map;
import java.util.Objects;

/** Immutable provider-specific configuration. Values may contain credentials. */
public final class StorageConfiguration {
    private final Map<String, String> values;

    public StorageConfiguration(Map<String, String> values) {
        this.values = Map.copyOf(values);
    }

    public String require(String key) {
        String value = values.get(Objects.requireNonNull(key));
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Missing storage configuration: " + key);
        }
        return value;
    }

    public String getOrDefault(String key, String fallback) {
        return values.getOrDefault(key, fallback);
    }

    /** Trusted provider-specific settings, with the supplied prefix removed. */
    public Map<String,String> prefixed(String prefix) {
        if(prefix==null || prefix.isEmpty()) throw new IllegalArgumentException("Invalid prefix");
        var result=new java.util.HashMap<String,String>();
        values.forEach((key,value)->{
            if(key.startsWith(prefix)) result.put(key.substring(prefix.length()),value);
        });
        return Map.copyOf(result);
    }

    @Override
    public String toString() {
        return "StorageConfiguration[redacted]";
    }
}
