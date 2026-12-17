package dk.dc.riddler.processing.process;

import java.io.IOException;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import static org.junit.jupiter.api.Assertions.*;

@EnabledOnOs(OS.LINUX)
class RuntimeLeaseTest {
    @TempDir Path directory;

    @Test void exclusiveUntilReleased()throws Exception{
        try(var first=RuntimeLease.acquire(directory)){
            assertThrows(IOException.class,()->RuntimeLease.acquire(directory));
        }
        try(var next=RuntimeLease.acquire(directory)){
            assertNotNull(next);
        }
    }
}
