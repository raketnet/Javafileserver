package dk.dc.riddler.benchmarks;

import dk.dc.riddler.core.BlobDescriptor;
import dk.dc.riddler.core.BlobId;
import dk.dc.riddler.core.StorageUtil;
import dk.dc.riddler.core.UploadPolicy;
import dk.dc.riddler.filesystem.FilesystemBlobStore;
import org.openjdk.jmh.annotations.*;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;
import java.util.concurrent.TimeUnit;

@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Warmup(iterations=3,time=1)
@Measurement(iterations=5,time=1)
@Fork(value=2,jvmArgsAppend={"-Xms512m","-Xmx512m"})
public class FilesystemBenchmark {
    @State(Scope.Thread)
    public static class Fixture {
        @Param({"4096","1048576","10485760"})
        public int bytes;
        private byte[] content;
        private Path root;
        private FilesystemBlobStore store;
        private BlobId existing;
        private UploadPolicy policy;

        @Setup(Level.Trial)
        public void setup() throws IOException {
            content=new byte[bytes];
            new Random(42).nextBytes(content);
            policy=new UploadPolicy(UploadPolicy.DEFAULT_MAX_BYTES);
            root=Files.createTempDirectory("riddler-jmh-");
            store=new FilesystemBlobStore(root,UploadPolicy.DEFAULT_MAX_BYTES);
            existing=BlobId.random();
            store.put(existing,new ByteArrayInputStream(content));
        }

        @TearDown(Level.Trial)
        public void cleanup() throws IOException {
            if(root==null)return;
            try {
                if(store!=null)store.close();
            } finally {
                try(var paths=Files.list(root)){
                    for(Path path:paths.toList())Files.delete(path);
                }
                Files.delete(root);
            }
        }
    }

    @Benchmark public long boundedCopy(Fixture f)throws IOException{
        return f.policy.limit(new ByteArrayInputStream(f.content))
                .transferTo(OutputStream.nullOutputStream());
    }

    @Benchmark public String streamSha256(Fixture f)throws IOException{
        return StorageUtil.sha256(new ByteArrayInputStream(f.content));
    }

    @Benchmark public long readBlob(Fixture f)throws IOException{
        try(var input=f.store.open(f.existing)){
            return input.transferTo(OutputStream.nullOutputStream());
        }
    }

    @Benchmark public BlobDescriptor verifyBlob(Fixture f)throws IOException{
        return f.store.find(f.existing).orElseThrow();
    }

    /** Includes durable deletion to keep disk usage bounded during time-based runs. */
    @Benchmark public BlobDescriptor publishAndDelete(Fixture f)throws IOException{
        BlobId id=BlobId.random();
        try {
            return f.store.put(id,new ByteArrayInputStream(f.content));
        } finally {
            if(!f.store.delete(id))throw new IOException("Benchmark publication missing");
        }
    }
}
