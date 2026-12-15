package dk.dc.riddler.postgres;

import dk.dc.riddler.core.FileStorage;
import dk.dc.riddler.core.UploadPolicy;
import dk.dc.riddler.spi.StorageConfiguration;
import dk.dc.riddler.spi.StorageProvider;

public final class PostgresStorageProvider implements StorageProvider {
    @Override
    public String id() {
        return "postgres";
    }

    @Override
    public FileStorage open(StorageConfiguration configuration) {
        return new PostgresStorage(
                configuration.require("DB_URL"),
                configuration.require("DB_USER"),
                configuration.require("DB_PASSWORD"),
                Long.parseLong(configuration.getOrDefault("MAX_UPLOAD_BYTES",
                        Long.toString(UploadPolicy.DEFAULT_MAX_BYTES))));
    }
}
