package dk.dc.riddler.filesystem;

import dk.dc.riddler.core.BlobDescriptor;
import dk.dc.riddler.core.BlobId;
import dk.dc.riddler.core.BlobStore;
import dk.dc.riddler.core.StorageUtil;
import dk.dc.riddler.core.UploadPolicy;

import java.io.IOException;
import java.io.InputStream;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable blobs on a trusted local filesystem supporting hard links and directory fsync.
 * Publication is atomic and never replaces an existing identity. The deployment must
 * prevent external modifications to the root and coordinate readers and cleanup.
 */
public final class FilesystemBlobStore implements BlobStore {
    private final Path root;
    private final UploadPolicy uploadPolicy;

    public FilesystemBlobStore(Path root, long maxBytes) throws IOException {
        this.uploadPolicy = new UploadPolicy(maxBytes);
        this.root = root.toAbsolutePath().normalize();
        Files.createDirectories(this.root);
        // Fail closed on platforms that cannot provide the required durability primitive.
        forceDirectory();
    }

    private Path path(BlobId id) {
        return root.resolve(Objects.requireNonNull(id, "id").value() + ".blob");
    }

    private void forceDirectory() throws IOException {
        try (var channel = FileChannel.open(root, StandardOpenOption.READ)) {
            channel.force(true);
        }
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public BlobDescriptor put(BlobId id, InputStream content) throws IOException {
        Path target = path(id);
        Objects.requireNonNull(content, "content");
        Path staging = Files.createTempFile(root, ".staging-", ".tmp");
        Throwable failure = null;
        try {
            var digest = sha256();
            long size;
            // Do not close the DigestInputStream: the source belongs to the caller.
            var input = new DigestInputStream(uploadPolicy.limit(content), digest);
            try (var channel = FileChannel.open(staging, StandardOpenOption.WRITE)) {
                size = input.transferTo(Channels.newOutputStream(channel));
                channel.force(true);
            }
            // Unlike ATOMIC_MOVE, createLink never replaces an existing target.
            Files.createLink(target, staging);
            forceDirectory();
            return new BlobDescriptor(id, size, HexFormat.of().formatHex(digest.digest()));
        } catch (IOException | RuntimeException | Error e) {
            failure = e;
            throw e;
        } finally {
            try {
                Files.deleteIfExists(staging);
                forceDirectory();
            } catch (IOException | RuntimeException cleanup) {
                if (failure != null) failure.addSuppressed(cleanup);
                else throw cleanup;
            }
        }
    }

    @Override
    public Optional<BlobDescriptor> find(BlobId id) throws IOException {
        try (var channel = FileChannel.open(path(id), StandardOpenOption.READ)) {
            long size = channel.size();
            return Optional.of(new BlobDescriptor(id, size,
                    StorageUtil.sha256(Channels.newInputStream(channel))));
        } catch (NoSuchFileException e) {
            return Optional.empty();
        }
    }

    @Override
    public InputStream open(BlobId id) throws IOException {
        return Files.newInputStream(path(id));
    }

    @Override
    public boolean delete(BlobId id) throws IOException {
        boolean deleted = Files.deleteIfExists(path(id));
        // Also force on retry: a previous unlink may have had an uncertain outcome.
        forceDirectory();
        return deleted;
    }

    /**
     * Remove abandoned staging entries only while exclusive ownership is held
     * and no uploads can be running. Never removes published blob names.
     */
    public void recoverStaging() throws IOException {
        try (var entries = Files.list(root)) {
            for (Path entry : entries.filter(p -> {
                String name = p.getFileName().toString();
                return name.startsWith(".staging-") && name.endsWith(".tmp");
            }).toList()) {
                Files.deleteIfExists(entry);
            }
        }
        forceDirectory();
    }
}
