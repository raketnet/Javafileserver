package dk.dc.riddler.composed;

import dk.dc.riddler.core.FileStorage;
import dk.dc.riddler.service.LegacyMigration;
import dk.dc.riddler.service.StorageCoordinator;
import dk.dc.riddler.spi.StorageConfiguration;
import dk.dc.riddler.spi.StorageRegistry;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/** Explicit offline copy from a frozen legacy snapshot into provisioned composed storage. */
public final class LegacyMigrationCommand {
    private LegacyMigrationCommand() {}

    public static void main(String[] args) throws Exception {
        if (args.length != 1 || !"copy".equals(args[0])) {
            throw new IllegalArgumentException("Expected explicit copy command");
        }
        long count = copy(System.getenv());
        System.out.println("Verified destination records: " + count);
    }

    public static long copy(Map<String, String> environment) throws Exception {
        var config = new StorageConfiguration(environment);
        if (!"true".equals(config.getOrDefault("MIGRATION_OFFLINE_SNAPSHOT", "false"))) {
            throw new IllegalArgumentException("Explicit offline snapshot acknowledgement required");
        }
        int pageSize = Integer.parseInt(config.getOrDefault("MIGRATION_PAGE_SIZE", "100"));
        if (pageSize < 1 || pageSize > 1000) throw new IllegalArgumentException("Invalid page size");
        String sourceType = config.require("SOURCE_STORAGE_TYPE");
        var sourceValues = new HashMap<String, String>();
        switch (sourceType) {
            case "filesystem" -> {
                Path source = Path.of(config.require("SOURCE_STORAGE_PATH")).toRealPath();
                Path target = Path.of(config.require("STORAGE_PATH")).toRealPath();
                if (!Files.isDirectory(source) || source.startsWith(target) || target.startsWith(source)) {
                    throw new IllegalArgumentException("Source and destination must be separate directories");
                }
                sourceValues.put("STORAGE_PATH", source.toString());
            }
            case "postgres" -> {
                String url = config.require("SOURCE_DB_URL");
                if (url.equals(config.require("DB_URL"))) {
                    throw new IllegalArgumentException("Source and destination database URLs must differ");
                }
                sourceValues.put("DB_URL", url);
                sourceValues.put("DB_USER", config.require("SOURCE_DB_USER"));
                sourceValues.put("DB_PASSWORD", config.require("SOURCE_DB_PASSWORD"));
            }
            default -> throw new IllegalArgumentException("Expected filesystem or postgres legacy snapshot");
        }
        var registry = StorageRegistry.discover(LegacyMigrationCommand.class.getClassLoader());
        try (FileStorage destination = new ComposedStorageProvider().open(config);
             FileStorage source = registry.require(sourceType).open(new StorageConfiguration(sourceValues))) {
            return LegacyMigration.copy(source, (StorageCoordinator) destination, pageSize);
        }
    }
}
