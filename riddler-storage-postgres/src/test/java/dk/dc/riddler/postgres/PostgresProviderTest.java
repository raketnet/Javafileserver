package dk.dc.riddler.postgres;

import dk.dc.riddler.spi.StorageRegistry;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PostgresProviderTest {
    @Test void discoversProviderWithoutOpeningDatabase() {
        assertEquals("postgres", StorageRegistry.discover(getClass().getClassLoader())
                .require("postgres").id());
    }
}
