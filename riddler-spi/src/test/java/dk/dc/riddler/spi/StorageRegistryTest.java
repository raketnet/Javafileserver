package dk.dc.riddler.spi;

import dk.dc.riddler.core.FileStorage;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Map;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;

class StorageRegistryTest {
    private StorageProvider provider(String id) {
        return new StorageProvider() {
            public String id() { return id; }
            public FileStorage open(StorageConfiguration config) {
                throw new UnsupportedOperationException();
            }
        };
    }

    @Test void registersProvidersWithoutOpeningStorage() {
        var provider = provider("filesystem");
        var registry = new StorageRegistry(List.of(provider));
        assertSame(provider, registry.require("filesystem"));
        assertEquals(Set.of("filesystem"), registry.ids());
    }

    @Test void rejectsDuplicatesInvalidAndUnknownIdentifiers() {
        assertThrows(IllegalArgumentException.class,
                () -> new StorageRegistry(List.of(provider("same"), provider("same"))));
        assertThrows(IllegalArgumentException.class,
                () -> new StorageRegistry(List.of(provider("INVALID"))));
        assertThrows(IllegalArgumentException.class,
                () -> new StorageRegistry(List.of()).require("missing"));
    }

    @Test void configurationDoesNotExposeSecretsInToString() {
        var config = new StorageConfiguration(Map.of("password", "secret-value"));
        assertEquals("secret-value", config.require("password"));
        assertFalse(config.toString().contains("secret-value"));
        assertThrows(IllegalArgumentException.class, () -> config.require("missing"));
    }
}
