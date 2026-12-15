package dk.dc.riddler.s3;

import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.*;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.core.exception.SdkException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.UUID;

/** Remote identity marker. Provision only with exclusive administrative access. */
public final class S3Namespace {
    private final S3Client client;
    private final String bucket, prefix;

    public S3Namespace(S3Client client,String bucket,String prefix) {
        this.client=Objects.requireNonNull(client);
        if(bucket==null || bucket.isBlank() || prefix==null || !prefix.matches("[a-zA-Z0-9/_-]+")
                || prefix.startsWith("/") || !prefix.endsWith("/"))
            throw new IllegalArgumentException("Invalid remote namespace");
        this.bucket=bucket;
        this.prefix=prefix;
    }

    private String marker() { return prefix+".riddler-cas-namespace"; }

    /** Never replaces a marker or binds a populated prefix. Not a distributed lock. */
    public void initialize(UUID namespace) throws IOException {
        Objects.requireNonNull(namespace);
        try {
            var listing=client.listObjectsV2(r->r.bucket(bucket).prefix(prefix).maxKeys(1));
            if(!listing.contents().isEmpty() || Boolean.TRUE.equals(listing.isTruncated()))
                throw new IOException("Remote namespace must be empty");
            client.putObject(PutObjectRequest.builder().bucket(bucket).key(marker())
                    .ifNoneMatch("*").build(),RequestBody.fromString(namespace.toString(),StandardCharsets.US_ASCII));
        } catch(SdkException e) { throw new IOException("Remote namespace initialization failed; inspect before retry",e); }
    }

    public UUID read() throws IOException {
        try(var in=client.getObject(GetObjectRequest.builder().bucket(bucket).key(marker()).build())) {
            byte[] bytes=in.readNBytes(37);
            if(bytes.length!=36) throw new IOException("Invalid remote namespace marker length");
            String text=new String(bytes,StandardCharsets.US_ASCII);
            try {
                UUID id=UUID.fromString(text);
                if(!id.toString().equals(text)) throw new IllegalArgumentException("Non-canonical UUID");
                return id;
            } catch(IllegalArgumentException e) { throw new IOException("Invalid remote namespace marker",e); }
        } catch(SdkException e) { throw new IOException("Remote namespace read failed",e); }
    }

    public void verify(UUID expected) throws IOException {
        if(!Objects.requireNonNull(expected).equals(read())) throw new IOException("Remote namespace mismatch");
    }
}
