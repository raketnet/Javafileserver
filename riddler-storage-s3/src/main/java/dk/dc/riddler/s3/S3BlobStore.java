package dk.dc.riddler.s3;

import dk.dc.riddler.core.*;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.*;
import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.Semaphore;

/** Immutable remote blob adapter for a dedicated S3 namespace. */
public final class S3BlobStore implements BlobStore {
    private final S3Client client;
    private final String bucket, prefix;
    private final Path staging;
    private final UploadPolicy policy;
    private final Semaphore slots;
    private final int maxConcurrent;
    private volatile Throwable stagingFailure;

    /** Owns the client after successful construction. Requires dedicated unversioned namespace. */
    public S3BlobStore(S3Client client,String bucket,String prefix,Path staging,long maxBytes,int maxConcurrent)
            throws IOException {
        this.client=Objects.requireNonNull(client);
        if(bucket==null || bucket.isBlank() || prefix==null || !prefix.matches("[a-zA-Z0-9/_-]+")
                || prefix.startsWith("/") || !prefix.endsWith("/") || maxConcurrent<1
                || maxBytes>5L*1024*1024*1024)
            throw new IllegalArgumentException("Invalid S3 storage settings");
        this.bucket=bucket;
        this.prefix=prefix;
        this.policy=new UploadPolicy(maxBytes);
        this.maxConcurrent=maxConcurrent;
        this.slots=new Semaphore(maxConcurrent);
        this.staging=Files.createDirectories(staging.toAbsolutePath().normalize());
    }

    private String key(BlobId id) { return prefix+Objects.requireNonNull(id).value()+".blob"; }
    private static MessageDigest digest() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch(NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    @Override public BlobDescriptor put(BlobId id,InputStream content) throws IOException {
        String key=key(id);
        Objects.requireNonNull(content);
        if(stagingFailure!=null) throw new IOException("S3 staging cleanup failed; restart after exclusive recovery",stagingFailure);
        if(!slots.tryAcquire()) throw new UploadCapacityException();
        Path file=null;
        Throwable failure=null;
        try {
            if(stagingFailure!=null) throw new IOException("S3 staging cleanup failed; restart after exclusive recovery",stagingFailure);
            file=Files.createTempFile(staging,".s3-stage-",".tmp");
            var hash=digest();
            long size;
            var input=new DigestInputStream(policy.limit(content),hash);
            try(var out=Files.newOutputStream(file)) { size=input.transferTo(out); }
            byte[] checksum=hash.digest();
            String hex=HexFormat.of().formatHex(checksum);
            client.putObject(PutObjectRequest.builder().bucket(bucket).key(key)
                .ifNoneMatch("*").contentLength(size)
                .checksumSHA256(Base64.getEncoder().encodeToString(checksum))
                .metadata(Map.of("sha256",hex)).build(),RequestBody.fromFile(file));
            return new BlobDescriptor(id,size,hex);
        } catch(SdkException e) {
            var wrapped=new IOException("Conditional S3 publication failed; outcome may be uncertain",e);
            failure=wrapped;
            throw wrapped;
        } catch(IOException | RuntimeException | Error e) {
            failure=e;
            throw e;
        } finally {
            try {
                if(file!=null) Files.deleteIfExists(file);
            } catch(IOException | RuntimeException e) {
                stagingFailure=e;
                if(failure!=null) failure.addSuppressed(e); else throw e;
            } finally { slots.release(); }
        }
    }

    @Override public Optional<BlobDescriptor> find(BlobId id) throws IOException {
        try(var in=client.getObject(GetObjectRequest.builder().bucket(bucket).key(key(id)).build())) {
            var hash=digest();
            long size=new DigestInputStream(in,hash).transferTo(OutputStream.nullOutputStream());
            return Optional.of(new BlobDescriptor(id,size,HexFormat.of().formatHex(hash.digest())));
        } catch(S3Exception e) {
            if(missing(e)) return Optional.empty();
            throw new IOException("S3 lookup failed",e);
        } catch(SdkException e) { throw new IOException("S3 lookup failed",e); }
    }

    @Override public InputStream open(BlobId id) throws IOException {
        try { return client.getObject(GetObjectRequest.builder().bucket(bucket).key(key(id)).build()); }
        catch(SdkException e) { throw new IOException("S3 open failed",e); }
    }

    @Override public boolean delete(BlobId id) throws IOException {
        String key=key(id);
        try {
            boolean existed;
            try {
                client.headObject(HeadObjectRequest.builder().bucket(bucket).key(key).build());
                existed=true;
            } catch(S3Exception e) {
                if(!missing(e)) throw e;
                existed=false;
            }
            client.deleteObject(DeleteObjectRequest.builder().bucket(bucket).key(key).build());
            return existed;
        } catch(SdkException e) { throw new IOException("S3 deletion failed; outcome may be uncertain",e); }
    }

    private static boolean missing(S3Exception e) {
        if(e.statusCode()!=404) return false;
        String code=e.awsErrorDetails()==null?null:e.awsErrorDetails().errorCode();
        return "NoSuchKey".equals(code) || "NotFound".equals(code) || "404".equals(code);
    }

    /** Offline only: caller holds exclusive ownership of the dedicated staging root. */
    public void recoverStaging(StorageOwnership ownership) throws IOException {
        Objects.requireNonNull(ownership).ensureHeld();
        // Drain all permits without waiting: reject invocation during a local upload.
        if(!slots.tryAcquire(maxConcurrent)) throw new IOException("Uploads active during staging recovery");
        try(var entries=Files.newDirectoryStream(staging,".s3-stage-*.tmp")) {
            for(Path entry:entries) {
                ownership.ensureHeld();
                if(!Files.isRegularFile(entry,LinkOption.NOFOLLOW_LINKS))
                    throw new IOException("Unexpected entry in staging directory");
                Files.deleteIfExists(entry);
            }
        } finally { slots.release(maxConcurrent); }
    }

    @Override public void close() { client.close(); }
}
