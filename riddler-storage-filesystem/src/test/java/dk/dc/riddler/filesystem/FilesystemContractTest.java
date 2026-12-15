package dk.dc.riddler.filesystem;

import dk.dc.riddler.core.FileStorage;
import dk.dc.riddler.testsupport.StorageContract;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;

class FilesystemContractTest extends StorageContract {
    @TempDir Path root;

    @Override
    protected FileStorage openStorage(long maxBytes) throws Exception {
        return new FilesystemStorage(root, maxBytes);
    }
}
