package dk.dc.riddler.server.config;

import dk.dc.riddler.core.UploadPolicy;
import dk.dc.riddler.spi.StorageConfiguration;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

public record ServerConfig(int port, long maxUploadBytes, String storageType,
                           StorageConfiguration storageConfiguration, SecuritySettings security) {
    public ServerConfig {
        if (port < 0 || port > 65535) throw new IllegalArgumentException("Invalid PORT");
        if (maxUploadBytes <= 0 || maxUploadBytes > Long.MAX_VALUE - 1048576)
            throw new IllegalArgumentException("Invalid MAX_UPLOAD_BYTES");
        Objects.requireNonNull(storageType);
        Objects.requireNonNull(storageConfiguration);
        Objects.requireNonNull(security);
        if(!storageConfiguration.getOrDefault("PROCESSING_PLUGINS","").isBlank()
                && !java.util.Set.of("cas","cas-s3").contains(storageType))
            throw new IllegalArgumentException("Processing requires CAS or CAS-S3");
        if(!security.development()) {
            if(!java.util.Set.of("cas","cas-s3").contains(storageType))
                throw new IllegalArgumentException("JWT mode requires CAS or CAS-S3");
            String tenant=storageConfiguration.require("CAS_TENANT_ID");
            if(!java.util.UUID.fromString(tenant).toString().equals(tenant))
                throw new IllegalArgumentException("Invalid CAS tenant");
        }
    }

    public static ServerConfig fromEnvironment(Map<String, String> env) {
        long max = Long.parseLong(value(env, "MAX_UPLOAD_BYTES",
                Long.toString(UploadPolicy.DEFAULT_MAX_BYTES)));
        var values = new HashMap<String, String>();
        env.forEach((key,val)->{if(key.startsWith("PROCESSING_")) values.put(key,val);});
        values.put("CAS_METRICS_PORT",value(env,"CAS_METRICS_PORT","0"));
        values.put("CAS_MAX_CONCURRENT_UPLOADS",value(env,"CAS_MAX_CONCURRENT_UPLOADS","32"));
        values.put("CAS_UPLOAD_BYTE_BUDGET",value(env,"CAS_UPLOAD_BYTE_BUDGET",
                Long.toString(max > Long.MAX_VALUE/32 ? Long.MAX_VALUE : max*32)));
        values.put("CAS_SINGLE_HOST", value(env, "CAS_SINGLE_HOST", "false"));
        values.put("CAS_TENANT_ID", value(env, "CAS_TENANT_ID", ""));
        values.put("CAS_GC_INTERVAL_MS", value(env, "CAS_GC_INTERVAL_MS", "5000"));
        values.put("CAS_GC_BATCH_SIZE", value(env, "CAS_GC_BATCH_SIZE", "100"));
        values.put("CAS_S3_SINGLE_HOST", value(env, "CAS_S3_SINGLE_HOST", "false"));
        values.put("CAS_S3_RECONCILE_INTERVAL_MS", value(env, "CAS_S3_RECONCILE_INTERVAL_MS", "30000"));
        values.put("CAS_S3_RECONCILE_BATCH_SIZE", value(env, "CAS_S3_RECONCILE_BATCH_SIZE", "10"));
        values.put("S3_ENDPOINT", value(env, "S3_ENDPOINT", ""));
        values.put("S3_REGION", value(env, "S3_REGION", "us-east-1"));
        values.put("S3_BUCKET", value(env, "S3_BUCKET", ""));
        values.put("S3_PREFIX", value(env, "S3_PREFIX", ""));
        values.put("S3_ACCESS_KEY", value(env, "S3_ACCESS_KEY", ""));
        values.put("S3_SECRET_KEY", value(env, "S3_SECRET_KEY", ""));
        values.put("S3_ALLOW_HTTP", value(env, "S3_ALLOW_HTTP", "false"));
        values.put("COMPOSED_SINGLE_HOST", value(env, "COMPOSED_SINGLE_HOST", "false"));
        values.put("STORAGE_PATH", value(env, "STORAGE_PATH", "./data"));
        values.put("DB_URL", value(env, "DB_URL", "jdbc:postgresql://localhost:5432/riddler"));
        values.put("DB_USER", value(env, "DB_USER", "riddler"));
        values.put("DB_PASSWORD", value(env, "DB_PASSWORD", "riddler"));
        values.put("MAX_UPLOAD_BYTES", Long.toString(max));
        int port = Integer.parseInt(value(env, "PORT", "7070"));
        if (port == 0) throw new IllegalArgumentException("Invalid PORT");
        return new ServerConfig(port, max,
                value(env, "STORAGE_TYPE", "filesystem").toLowerCase(Locale.ROOT),
                new StorageConfiguration(values), SecuritySettings.fromEnvironment(env));
    }

    private static String value(Map<String, String> env, String key, String fallback) {
        String value = env.get(key);
        return value == null || value.isBlank() ? fallback : value;
    }
}
