package dk.dc.riddler.filesystem;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.ByteArrayInputStream;
import java.nio.file.Path;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

class FilesystemConcurrentListTest {
    @TempDir Path root;

    @Test void listingToleratesConcurrentPublicationAndDeletion() throws Exception {
        try(var store=new FilesystemStorage(root);
            var executor=Executors.newFixedThreadPool(4)) {
            var start=new CountDownLatch(1);
            var tasks=new java.util.ArrayList<Future<?>>();
            for(int worker=0;worker<3;worker++) {
                tasks.add(executor.submit(()->{
                    start.await();
                    for(int i=0;i<200;i++){
                        var record=store.save("fixture.bin","application/octet-stream",
                                new ByteArrayInputStream(new byte[]{1,2,3}));
                        assertTrue(store.delete(record.id()));
                    }
                    return null;
                }));
            }
            tasks.add(executor.submit(()->{
                start.await();
                for(int i=0;i<1000;i++){
                    var records=store.list(20,0);
                    assertTrue(records.size()<=20);
                    for(var record:records)assertEquals(3,record.size());
                }
                return null;
            }));
            start.countDown();
            for(var task:tasks)task.get(30,TimeUnit.SECONDS);
            assertTrue(store.list(20,0).isEmpty());
        }
    }
}
