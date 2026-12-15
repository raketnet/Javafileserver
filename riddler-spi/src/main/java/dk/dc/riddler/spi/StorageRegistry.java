package dk.dc.riddler.spi;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.ServiceLoader;
import java.util.Set;

/** Immutable registry. Duplicate identifiers are rejected at startup. */
public final class StorageRegistry {
    private final Map<String, StorageProvider> providers;

    public StorageRegistry(Iterable<? extends StorageProvider> discovered) {
        var entries = new LinkedHashMap<String, StorageProvider>();
        for (StorageProvider provider : discovered) {
            Objects.requireNonNull(provider, "provider");
            String id = Objects.requireNonNull(provider.id(), "provider id");
            if (!id.matches("[a-z][a-z0-9-]*")) {
                throw new IllegalArgumentException("Invalid storage provider identifier: " + id);
            }
            if (entries.putIfAbsent(id, provider) != null) {
                throw new IllegalArgumentException("Duplicate storage provider: " + id);
            }
        }
        providers = Map.copyOf(entries);
    }

    public static StorageRegistry discover(ClassLoader loader) {
        return new StorageRegistry(ServiceLoader.load(StorageProvider.class, loader));
    }

    public StorageProvider require(String id) {
        StorageProvider provider = providers.get(id);
        if (provider == null) {
            throw new IllegalArgumentException("Unknown storage provider: " + id);
        }
        return provider;
    }

    public Set<String> ids() {
        return providers.keySet();
    }
}
