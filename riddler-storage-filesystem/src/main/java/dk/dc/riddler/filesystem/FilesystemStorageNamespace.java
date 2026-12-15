package dk.dc.riddler.filesystem;

import dk.dc.riddler.core.StorageException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Objects;
import java.util.UUID;

/** Durable identity marker for a dedicated, trusted local blob directory. */
public final class FilesystemStorageNamespace {
    private static final String MARKER = ".riddler-namespace";
    private static final String LOCK = ".riddler-owner.lock";

    private FilesystemStorageNamespace() {}

    /** Explicit provisioning only, under exclusive ownership of the supplied root. */
    public static void initialize(Path root, UUID namespace) throws IOException {
        Objects.requireNonNull(namespace);
        try (var entries = Files.list(root)) {
            if (entries.anyMatch(p -> !LOCK.equals(p.getFileName().toString()))) {
                throw new StorageException("Blob root must be empty before initialization");
            }
        }
        Path staging = Files.createTempFile(root, ".namespace-", ".tmp");
        try {
            try (var channel = FileChannel.open(staging, StandardOpenOption.WRITE)) {
                var bytes = ByteBuffer.wrap(namespace.toString().getBytes(StandardCharsets.US_ASCII));
                while (bytes.hasRemaining()) channel.write(bytes);
                channel.force(true);
            }
            Files.createLink(root.resolve(MARKER), staging);
            forceDirectory(root);
        } finally {
            Files.deleteIfExists(staging);
            forceDirectory(root);
        }
    }

    public static UUID read(Path root) throws IOException {
        try (var channel = FileChannel.open(root.resolve(MARKER),
                StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
            if (channel.size() != 36) throw new StorageException("Invalid blob namespace marker");
            var buffer = ByteBuffer.allocate(36);
            while (buffer.hasRemaining()) {
                if (channel.read(buffer) < 0) throw new StorageException("Incomplete namespace marker");
            }
            String text = new String(buffer.array(), StandardCharsets.US_ASCII);
            try {
                UUID id = UUID.fromString(text);
                if (!id.toString().equals(text)) throw new IllegalArgumentException("Non-canonical UUID");
                return id;
            } catch (IllegalArgumentException e) {
                throw new StorageException("Invalid blob namespace marker", e);
            }
        }
    }

    private static void forceDirectory(Path root) throws IOException {
        try (var channel = FileChannel.open(root, StandardOpenOption.READ)) {
            channel.force(true);
        }
    }
}
