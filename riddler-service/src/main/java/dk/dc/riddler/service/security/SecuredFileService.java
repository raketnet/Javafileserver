package dk.dc.riddler.service.security;

import dk.dc.riddler.core.FileRecord;
import dk.dc.riddler.service.DownloadHandle;
import dk.dc.riddler.service.FileService;
import dk.dc.riddler.service.UploadRequest;
import java.io.IOException;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Authorization boundary for authenticated callers; lifecycle remains with composition root. */
public final class SecuredFileService {
    private final FileService delegate;
    private final AuthorizationPolicy policy;

    public SecuredFileService(FileService delegate,AuthorizationPolicy policy) {
        this.delegate=Objects.requireNonNull(delegate);
        this.policy=Objects.requireNonNull(policy);
    }

    public FileRecord upload(SecurityContext identity,UploadRequest request) throws IOException {
        policy.require(identity,Permission.WRITE);
        return delegate.upload(request);
    }

    public Optional<FileRecord> find(SecurityContext identity,UUID id) throws IOException {
        policy.require(identity,Permission.READ);
        return delegate.find(id);
    }

    public List<FileRecord> list(SecurityContext identity,int limit,int offset) throws IOException {
        policy.require(identity,Permission.READ);
        return delegate.list(limit,offset);
    }

    public boolean supportsFilePages() { return delegate.supportsFilePages(); }

    public List<FileRecord> listAfter(SecurityContext identity,dk.dc.riddler.core.cas.FileCursor after,int limit) throws IOException {
        policy.require(identity,Permission.READ);
        return delegate.listAfter(after,limit);
    }

    public DownloadHandle download(SecurityContext identity,UUID id) throws IOException {
        policy.require(identity,Permission.READ);
        return delegate.download(id);
    }

    public boolean delete(SecurityContext identity,UUID id) throws IOException {
        policy.require(identity,Permission.DELETE);
        return delegate.delete(id);
    }
}
