package dk.dc.riddler.server.config;

import org.junit.jupiter.api.Test;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class ServerConfigTest {
    @Test void defaultsAndOverrides() {
        var defaults = ServerConfig.fromEnvironment(Map.of());
        assertEquals(7070, defaults.port());
        assertEquals("filesystem", defaults.storageType());
        assertEquals(26214400L, defaults.maxUploadBytes());
        var config = ServerConfig.fromEnvironment(Map.of("PORT", "8080", "STORAGE_TYPE", "POSTGRES",
                "MAX_UPLOAD_BYTES", "10", "DB_PASSWORD", "secret-value"));
        assertEquals("postgres", config.storageType());
        assertEquals(8080, config.port());
        assertEquals("10", config.storageConfiguration().require("MAX_UPLOAD_BYTES"));
        assertFalse(config.toString().contains("secret-value"));
    }

    @Test void rejectsInvalidLimitsAndPorts() {
        assertThrows(IllegalArgumentException.class,
                () -> ServerConfig.fromEnvironment(Map.of("PORT", "0")));
        assertThrows(IllegalArgumentException.class,
                () -> ServerConfig.fromEnvironment(Map.of("MAX_UPLOAD_BYTES", "-1")));
    }
}
