package dk.dc.riddler.spi;

import dk.dc.riddler.core.FileStorage;
import java.io.IOException;

/** Startup-discovered factory. Providers must be stateless and must not allocate resources until open. */
public interface StorageProvider {
    String id();

    /** Returns an initialized storage instance owned by the caller. */
    FileStorage open(StorageConfiguration configuration) throws IOException;
}
