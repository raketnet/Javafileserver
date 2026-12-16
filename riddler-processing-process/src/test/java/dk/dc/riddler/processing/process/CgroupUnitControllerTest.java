package dk.dc.riddler.processing.process;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class CgroupUnitControllerTest {
    @TempDir Path directory;

    @Test void verifiesEmptyGroupAfterStop()throws IOException{
        Path events=directory.resolve("cgroup.events");
        Files.writeString(events,"populated 1\nfrozen 0\n");
        var calls=new AtomicInteger();
        var controller=new CgroupUnitController(events,budget->{
            calls.incrementAndGet();
            Files.writeString(events,"populated 0\nfrozen 0\n");
        });
        controller.stopAndVerify(Duration.ofSeconds(1));
        assertEquals(1,calls.get());
    }

    @Test void rejectsGroupThatRemainsPopulated()throws IOException{
        Path events=directory.resolve("cgroup.events");
        Files.writeString(events,"populated 1\n");
        var controller=new CgroupUnitController(events,budget->{});
        assertThrows(IOException.class,()->controller.stopAndVerify(Duration.ofMillis(50)));
    }

    @Test void rejectsMissingOrMalformedStatus()throws IOException{
        Path events=directory.resolve("cgroup.events");
        assertThrows(IOException.class,()->CgroupUnitController.populated(events));
        for(String value:new String[]{"frozen 0\n","populated 2\n",
                "populated 0\npopulated 1\n","populated 0 extra\n"}){
            Files.writeString(events,value);
            assertThrows(IOException.class,()->CgroupUnitController.populated(events));
        }
    }

    @Test void propagatesStopFailure()throws IOException{
        Path events=directory.resolve("cgroup.events");
        Files.writeString(events,"populated 0\n");
        var controller=new CgroupUnitController(events,budget->{throw new IOException("Stop failed");});
        assertThrows(IOException.class,()->controller.stopAndVerify(Duration.ofSeconds(1)));
    }
}
