package dk.dc.riddler.processing.process;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;

/** Cooperative process-wide lease in an administrator-owned runtime directory.
 * The lock file must never be deleted or replaced while any owner can run.
 */
final class RuntimeLease implements AutoCloseable {
    private final FileChannel channel;
    private final FileLock lock;

    private RuntimeLease(FileChannel channel,FileLock lock){
        this.channel=channel;this.lock=lock;
    }

    static RuntimeLease acquire(Path directory)throws IOException{
        Path file=directory.resolve(".riddler-parser-runtime.lock");
        FileChannel channel=FileChannel.open(file,
                java.util.Set.of(StandardOpenOption.CREATE,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS),
                PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        try{
            FileLock lock=channel.tryLock();
            if(lock==null)throw new IOException("Parser runtime already owned");
            return new RuntimeLease(channel,lock);
        }catch(OverlappingFileLockException e){
            channel.close();
            throw new IOException("Parser runtime already owned",e);
        }catch(IOException|RuntimeException|Error e){
            try{channel.close();}catch(IOException close){e.addSuppressed(close);}
            throw e;
        }
    }

    @Override public void close()throws IOException{
        try{lock.release();}finally{channel.close();}
    }
}
