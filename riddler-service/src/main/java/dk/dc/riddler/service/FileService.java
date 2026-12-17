package dk.dc.riddler.service;

import dk.dc.riddler.core.FileRecord;
import dk.dc.riddler.core.FileStorage;
import dk.dc.riddler.core.StoredFileNotFoundException;
import dk.dc.riddler.core.UploadPolicy;
import java.io.IOException;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Transport-independent file use cases. Storage lifecycle belongs to the composition root. */
public final class FileService {
    private final FileStorage storage;
    private final UploadPolicy uploadPolicy;

    public FileService(FileStorage storage, long maxUploadBytes) {
        this.storage = Objects.requireNonNull(storage, "storage");
        this.uploadPolicy = new UploadPolicy(maxUploadBytes);
    }

    public FileRecord upload(UploadRequest request) throws IOException {
        Objects.requireNonNull(request, "request");
        return storage.save(request.name(), request.contentType(),
                uploadPolicy.limit(request.content()));
    }

    public Optional<FileRecord> find(UUID id) throws IOException {
        return storage.find(Objects.requireNonNull(id, "id"));
    }

    public List<FileRecord> list(int limit, int offset) throws IOException {
        return storage.list(Math.clamp(limit, 1, 100), Math.max(0, offset));
    }

    public boolean supportsFilePages() {
        return storage instanceof dk.dc.riddler.core.FilePageReader reader && reader.supportsFilePages();
    }

    public List<FileRecord> listAfter(dk.dc.riddler.core.cas.FileCursor after,int limit) throws IOException {
        if(limit<1 || limit>100) throw new IllegalArgumentException("Invalid cursor page size");
        if(!(storage instanceof dk.dc.riddler.core.FilePageReader reader) || !reader.supportsFilePages())
            throw new UnsupportedOperationException("Cursor pagination unavailable");
        return reader.listAfter(after,limit);
    }

    public DownloadHandle download(UUID id) throws IOException {
        var metadata = find(id).orElseThrow(() -> new StoredFileNotFoundException(id));
        return new DownloadHandle(metadata, storage.open(id));
    }

    public boolean delete(UUID id) throws IOException {
        return storage.delete(Objects.requireNonNull(id, "id"));
    }
}
