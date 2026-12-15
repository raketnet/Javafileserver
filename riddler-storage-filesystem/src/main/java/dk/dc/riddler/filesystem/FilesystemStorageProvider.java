package dk.dc.riddler.filesystem;

import dk.dc.riddler.core.FileStorage;
import dk.dc.riddler.core.UploadPolicy;
import dk.dc.riddler.spi.StorageConfiguration;
import dk.dc.riddler.spi.StorageProvider;

import java.io.IOException;
import java.nio.file.Path;

public final class FilesystemStorageProvider implements StorageProvider {
    @Override
    public String id() {
        return "filesystem";
    }

    @Override
    public FileStorage open(StorageConfiguration configuration) throws IOException {
        return new FilesystemStorage(
                Path.of(configuration.getOrDefault("STORAGE_PATH", "./data")),
                Long.parseLong(configuration.getOrDefault("MAX_UPLOAD_BYTES",
                        Long.toString(UploadPolicy.DEFAULT_MAX_BYTES))));
    }
}
