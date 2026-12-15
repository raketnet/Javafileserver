package dk.dc.riddler.postgres;

import dk.dc.riddler.core.FileStorage;
import dk.dc.riddler.testsupport.StorageContract;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
class PostgresContractTest extends StorageContract {
    @Container
    final PostgreSQLContainer<?> database = new PostgreSQLContainer<>("postgres:17");

    @Override
    protected FileStorage openStorage(long maxBytes) {
        return new PostgresStorage(database.getJdbcUrl(), database.getUsername(),
                database.getPassword(), maxBytes);
    }
}
