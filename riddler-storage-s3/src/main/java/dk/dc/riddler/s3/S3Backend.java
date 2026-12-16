package dk.dc.riddler.s3;

import dk.dc.riddler.core.StorageOwnership;
import software.amazon.awssdk.auth.credentials.*;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Objects;
import java.util.UUID;

/** SDK construction and ownership remain inside the S3 adapter. */
public final class S3Backend {
    private final URI endpoint;
    private final String region,bucket,prefix,accessKey,secretKey;

    public S3Backend(URI endpoint,String region,String bucket,String prefix,String accessKey,String secretKey,
                     boolean allowHttp) {
        this.endpoint=Objects.requireNonNull(endpoint);
        if(endpoint.getHost()==null || endpoint.getUserInfo()!=null || endpoint.getQuery()!=null
                || endpoint.getFragment()!=null || !(endpoint.getPath().isEmpty() || endpoint.getPath().equals("/"))
                || !("https".equals(endpoint.getScheme()) || allowHttp && "http".equals(endpoint.getScheme())))
            throw new IllegalArgumentException("Invalid S3 endpoint; HTTPS required except explicit development mode");
        this.region=Objects.requireNonNull(region);
        this.bucket=Objects.requireNonNull(bucket);
        this.prefix=Objects.requireNonNull(prefix);
        this.accessKey=Objects.requireNonNull(accessKey);
        this.secretKey=Objects.requireNonNull(secretKey);
    }

    private S3Client client() {
        return S3Client.builder().endpointOverride(endpoint).region(Region.of(region))
                .forcePathStyle(true)
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create(accessKey,secretKey)))
                .overrideConfiguration(c->c.apiCallTimeout(Duration.ofSeconds(30))
                        .apiCallAttemptTimeout(Duration.ofSeconds(10))).build();
    }

    /** Versioned or suspended buckets retain historical objects and violate cleanup semantics. */
    static void verifyUnversioned(S3Client client,String bucket) throws IOException {
        try {
            var versioning=client.getBucketVersioning(r->r.bucket(bucket));
            if(versioning.statusAsString()!=null && !versioning.statusAsString().isBlank())
                throw new IOException("CAS-S3 requires a bucket without versioning");
        } catch(software.amazon.awssdk.core.exception.SdkException e) {
            throw new IOException("Cannot verify S3 bucket versioning",e);
        }
    }

    public void initialize(UUID namespace) throws IOException {
        try(var client=client()) {
            verifyUnversioned(client,bucket);
            new S3Namespace(client,bucket,prefix).initialize(namespace);
        }
    }

    public S3BlobStore open(UUID namespace,Path staging,long maxBytes,int concurrent,StorageOwnership owner)
            throws IOException {
        var client=client();
        try {
            owner.ensureHeld();
            verifyUnversioned(client,bucket);
            new S3Namespace(client,bucket,prefix).verify(namespace);
            var store=new S3BlobStore(client,bucket,prefix,staging,maxBytes,concurrent);
            store.recoverStaging(owner);
            return store;
        } catch(IOException | RuntimeException | Error failure) {
            try { client.close(); } catch(RuntimeException e) { failure.addSuppressed(e); }
            throw failure;
        }
    }

    @Override public String toString() { return "S3Backend[redacted]"; }
}
