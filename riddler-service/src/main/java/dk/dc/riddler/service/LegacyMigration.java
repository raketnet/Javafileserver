package dk.dc.riddler.service;

import dk.dc.riddler.core.FileStorage;
import dk.dc.riddler.core.StorageException;
import java.io.IOException;
import java.util.Objects;

/** Offline, resumable copy of visible records; never mutates the source. */
public final class LegacyMigration {
    private LegacyMigration() {}

    public static long copy(FileStorage source, StorageCoordinator target, int pageSize) throws IOException {
        Objects.requireNonNull(source);
        Objects.requireNonNull(target);
        if (source == target) throw new IllegalArgumentException("Source and destination must differ");
        if (pageSize < 1 || pageSize > 1000) throw new IllegalArgumentException("Invalid page size");
        int offset = 0;
        while (true) {
            var page = source.list(pageSize, offset);
            if (page.isEmpty()) return offset;
            if (page.size() > pageSize) throw new StorageException("Invalid source page");
            for (var record : page) {
                try (var input = source.open(record.id())) {
                    target.importLegacy(record, input);
                }
            }
            offset = Math.addExact(offset, page.size());
        }
    }
}
