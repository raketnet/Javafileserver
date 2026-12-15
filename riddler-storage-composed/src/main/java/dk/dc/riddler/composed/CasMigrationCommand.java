package dk.dc.riddler.composed;

import dk.dc.riddler.service.LegacyMigration;
import dk.dc.riddler.spi.StorageConfiguration;
import java.nio.file.Path;
import java.util.Map;

/** Offline phase 3 snapshot copy; never switch a live namespace in place. */
public final class CasMigrationCommand {
    private CasMigrationCommand() {}

    public static long copy(Map<String,String> environment) throws Exception {
        var target = new StorageConfiguration(environment);
        if (!"true".equals(target.getOrDefault("MIGRATION_OFFLINE_SNAPSHOT","false")))
            throw new IllegalArgumentException("Explicit offline snapshot acknowledgement required");
        int page = Integer.parseInt(target.getOrDefault("MIGRATION_PAGE_SIZE","100"));
        if (page<1 || page>1000) throw new IllegalArgumentException("Invalid page size");
        Path sourceRoot=Path.of(target.require("SOURCE_STORAGE_PATH")).toRealPath();
        Path targetRoot=Path.of(target.require("STORAGE_PATH")).toRealPath();
        if (sourceRoot.startsWith(targetRoot) || targetRoot.startsWith(sourceRoot))
            throw new IllegalArgumentException("Source and target roots must be separate");
        String sourceUrl=target.require("SOURCE_DB_URL");
        if (sourceUrl.equals(target.require("DB_URL")))
            throw new IllegalArgumentException("Source and target databases must differ");
        var sourceConfig = new StorageConfiguration(Map.of(
                "STORAGE_PATH",sourceRoot.toString(),"DB_URL",sourceUrl,
                "DB_USER",target.require("SOURCE_DB_USER"),"DB_PASSWORD",target.require("SOURCE_DB_PASSWORD"),
                "COMPOSED_SINGLE_HOST","true"));
        try (var destination = CasStorageProvider.openOffline(target);
             var source = new ComposedStorageProvider().open(sourceConfig)) {
            long count=LegacyMigration.copy(source,destination,page);
            destination.retryCleanup();
            return count;
        }
    }

    public static void main(String[] args) throws Exception {
        if(args.length!=1 || !"copy".equals(args[0])) throw new IllegalArgumentException("Expected copy");
        System.out.println("Verified destination records: "+copy(System.getenv()));
    }
}
