package dk.dc.riddler.integration;

import dk.dc.riddler.composed.*;
import dk.dc.riddler.spi.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
class CasProviderTest {
    @Container final PostgreSQLContainer<?> db = new PostgreSQLContainer<>("postgres:17");
    @TempDir Path root;
    private Map<String,String> settings() {
        return new HashMap<>(Map.of("STORAGE_PATH",root.resolve("cas").toString(),
                "DB_URL",db.getJdbcUrl(),"DB_USER",db.getUsername(),"DB_PASSWORD",db.getPassword(),
                "CAS_SINGLE_HOST","true","CAS_TENANT_ID",UUID.randomUUID().toString(),
                "CAS_GC_INTERVAL_MS","10","CAS_GC_BATCH_SIZE","1","COMPOSED_SINGLE_HOST","true"));
    }

    @Test void provisionDiscoverRestartAndRejectWrongTenant() throws Exception {
        var env = settings();
        var c = new StorageConfiguration(env);
        var provider = StorageRegistry.discover(getClass().getClassLoader()).require("cas");
        assertThrows(IOException.class,()->provider.open(c));
        CasStorageProvider.initialize(c);
        UUID id;
        try (var storage = provider.open(c)) {
            id = storage.save("a","text/plain",new ByteArrayInputStream(new byte[]{1})).id();
            storage.save("b","text/plain",new ByteArrayInputStream(new byte[]{1}));
            assertThrows(IOException.class,()->provider.open(c));
        }
        try (var storage = provider.open(c); var in = storage.open(id)) {
            assertArrayEquals(new byte[]{1},in.readAllBytes());
            assertEquals(2,storage.list(10,0).size());
        }
        env.put("CAS_TENANT_ID",UUID.randomUUID().toString());
        assertThrows(IOException.class,()->provider.open(new StorageConfiguration(env)));
    }

    @Test void composedAndCasCannotOpenEachOthersNamespace() throws Exception {
        var env = settings();
        var c = new StorageConfiguration(env);
        ComposedStorageProvider.initialize(c);
        assertThrows(IOException.class,()->new CasStorageProvider().open(c));
        env.put("STORAGE_PATH",root.resolve("other").toString());
        assertThrows(IOException.class,()->CasStorageProvider.initialize(new StorageConfiguration(env)));
    }
}
