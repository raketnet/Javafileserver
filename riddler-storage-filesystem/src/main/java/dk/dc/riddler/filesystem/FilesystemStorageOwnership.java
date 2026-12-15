package dk.dc.riddler.filesystem;

import dk.dc.riddler.core.StorageOwnership;
import dk.dc.riddler.core.StorageException;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/**
 * Cooperative exclusive process lock for a trusted local storage root.
 * The lock file is never removed or replaced, including after normal shutdown.
 * Not a distributed lease or a fencing mechanism for remote storage.
 */
public final class FilesystemStorageOwnership implements StorageOwnership {
    private static final java.util.Set<Path> OWNED = new java.util.HashSet<>();
    private final Path lockPath;
    private final FileChannel channel;
    private final FileLock lock;

    private FilesystemStorageOwnership(Path lockPath, FileChannel channel, FileLock lock) {
        this.lockPath = lockPath;
        this.channel = channel;
        this.lock = lock;
    }

    public static synchronized FilesystemStorageOwnership acquire(Path root) throws IOException {
        Files.createDirectories(root);
        Path canonical = root.toRealPath();
        Path lockPath = canonical.resolve(".riddler-owner.lock");
        if (OWNED.contains(lockPath)) throw new StorageException("Storage root already owned");
        FileChannel channel = FileChannel.open(lockPath, StandardOpenOption.CREATE,
                StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
        try {
            FileLock lock;
            try {
                lock = channel.tryLock();
            } catch (OverlappingFileLockException e) {
                throw new StorageException("Storage root already owned", e);
            }
            if (lock == null) throw new StorageException("Storage root already owned");
            OWNED.add(lockPath);
            return new FilesystemStorageOwnership(lockPath, channel, lock);
        } catch (IOException | RuntimeException | Error failure) {
            try { channel.close(); } catch (IOException cleanup) { failure.addSuppressed(cleanup); }
            throw failure;
        }
    }

    @Override
    public synchronized void ensureHeld() throws IOException {
        if (!channel.isOpen() || !lock.isValid()) {
            throw new StorageException("Exclusive storage ownership is not held");
        }
    }

    @Override
    public synchronized void close() throws IOException {
        // Closing the dedicated channel releases its operating system lock.
        // Never unlink the lock path: another process could otherwise lock a new inode.
        synchronized (FilesystemStorageOwnership.class) {
            if (!channel.isOpen()) return;
            channel.close();
            OWNED.remove(lockPath);
        }
    }
}
