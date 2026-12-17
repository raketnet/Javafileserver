package dk.dc.riddler.processing.process;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.PosixFileAttributes;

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
        // A shared or replaceable directory undermines the cooperative lease.
        if(!directory.isAbsolute()||!directory.normalize().equals(directory)
                ||!directory.toRealPath().equals(directory))
            throw new IOException("Parser runtime directory must be a canonical absolute path");
        var attributes=Files.readAttributes(directory,PosixFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
        var account=directory.getFileSystem().getUserPrincipalLookupService()
                .lookupPrincipalByName(System.getProperty("user.name"));
        if(!attributes.isDirectory()||!attributes.owner().equals(account)
                ||!attributes.permissions().equals(PosixFilePermissions.fromString("rwx------")))
            throw new IOException("Parser runtime directory must be owned by the service account with mode 0700");
        Path file=directory.resolve(".riddler-parser-runtime.lock");
        FileChannel channel=FileChannel.open(file,
                java.util.Set.of(StandardOpenOption.CREATE,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS),
                PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        try{
            var lockAttributes=Files.readAttributes(file,PosixFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
            if(!lockAttributes.isRegularFile()||!lockAttributes.owner().equals(account)
                    ||!lockAttributes.permissions().equals(PosixFilePermissions.fromString("rw-------")))
                throw new IOException("Invalid parser runtime lock file");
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
