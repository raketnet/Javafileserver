package dk.dc.riddler.server.config;

import org.junit.jupiter.api.Test;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class ServerConfigTest {
    @Test void defaultsAndOverrides() {
        var defaults = ServerConfig.fromEnvironment(Map.of("SECURITY_MODE","development"));
        assertEquals(7070, defaults.port());
        assertEquals("filesystem", defaults.storageType());
        assertEquals(26214400L, defaults.maxUploadBytes());
        var config = ServerConfig.fromEnvironment(Map.of("SECURITY_MODE","development","PORT", "8080", "STORAGE_TYPE", "POSTGRES",
                "MAX_UPLOAD_BYTES", "10", "DB_PASSWORD", "secret-value"));
        assertEquals("postgres", config.storageType());
        assertEquals(8080, config.port());
        assertEquals("10", config.storageConfiguration().require("MAX_UPLOAD_BYTES"));
        assertFalse(config.toString().contains("secret-value"));
    }

    @Test void forwardsRemoteSettingsWithoutLoggingCredentials() {
        var config=ServerConfig.fromEnvironment(Map.of(
                "SECURITY_MODE","development","STORAGE_TYPE","CAS-S3","CAS_S3_SINGLE_HOST","true",
                "S3_ENDPOINT","https://storage.example.com","S3_BUCKET","test",
                "S3_PREFIX","blobs/","S3_ACCESS_KEY","access-example","S3_SECRET_KEY","secret-example"));
        assertEquals("cas-s3",config.storageType());
        assertEquals("true",config.storageConfiguration().require("CAS_S3_SINGLE_HOST"));
        assertEquals("https://storage.example.com",config.storageConfiguration().require("S3_ENDPOINT"));
        assertEquals("test",config.storageConfiguration().require("S3_BUCKET"));
        assertEquals("blobs/",config.storageConfiguration().require("S3_PREFIX"));
        assertEquals("access-example",config.storageConfiguration().require("S3_ACCESS_KEY"));
        assertEquals("secret-example",config.storageConfiguration().require("S3_SECRET_KEY"));
        assertEquals("false",config.storageConfiguration().require("S3_ALLOW_HTTP"));
        assertEquals("10",config.storageConfiguration().require("CAS_S3_RECONCILE_BATCH_SIZE"));
        assertFalse(config.toString().contains("secret-example"));
        assertFalse(config.toString().contains("access-example"));
    }

    @Test void secureByDefaultAndTenantBound() {
        assertThrows(IllegalArgumentException.class,()->ServerConfig.fromEnvironment(Map.of()));
        assertThrows(IllegalArgumentException.class,()->ServerConfig.fromEnvironment(Map.of("SECURITY_MODE","typo")));
        var env=new java.util.HashMap<>(Map.of("JWT_ISSUER","https://issuer.example","JWT_AUDIENCE","riddler",
                "JWT_JWKS_URI","https://issuer.example/keys","STORAGE_TYPE","cas",
                "CAS_TENANT_ID",java.util.UUID.randomUUID().toString()));
        assertFalse(ServerConfig.fromEnvironment(env).security().development());
        env.put("STORAGE_TYPE","filesystem");
        assertThrows(IllegalArgumentException.class,()->ServerConfig.fromEnvironment(env));
        env.put("STORAGE_TYPE","cas");
        env.remove("CAS_TENANT_ID");
        assertThrows(IllegalArgumentException.class,()->ServerConfig.fromEnvironment(env));
    }

    @Test void rejectsInvalidLimitsAndPorts() {
        assertThrows(IllegalArgumentException.class,
                () -> ServerConfig.fromEnvironment(Map.of("SECURITY_MODE","development","PORT", "0")));
        assertThrows(IllegalArgumentException.class,
                () -> ServerConfig.fromEnvironment(Map.of("SECURITY_MODE","development","MAX_UPLOAD_BYTES", "-1")));
    }
}
