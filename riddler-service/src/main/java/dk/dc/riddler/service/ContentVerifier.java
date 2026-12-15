package dk.dc.riddler.service;

import dk.dc.riddler.core.*;
import dk.dc.riddler.core.cas.*;
import java.io.*;
import java.util.*;

/** Bounded-memory content verification; caller holds the coordinator monitor. */
final class ContentVerifier {
    private final TenantId tenant;
    private final BlobStore blobs;
    private final UploadPolicy policy;
    ContentVerifier(TenantId tenant,BlobStore blobs,UploadPolicy policy) {
        this.tenant=tenant; this.blobs=blobs; this.policy=policy;
    }

    void verifySource(FileRecord expected, InputStream input) throws IOException {
        try {
            var digest = java.security.MessageDigest.getInstance("SHA-256");
            var stream = new java.security.DigestInputStream(policy.limit(input),digest);
            long size = stream.transferTo(java.io.OutputStream.nullOutputStream());
            if (size != expected.size() || !HexFormat.of().formatHex(digest.digest()).equals(expected.checksum()))
                throw new StorageException("Source bytes differ from metadata");
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The coordinator monitor prevents retirement/deletion throughout comparison and attach. */
    void verifyEqual(BlobDescriptor candidate, BlobReference winner) throws IOException {
        if (!winner.key().equals(ContentKey.from(tenant, candidate))) {
            throw new StorageException("Content catalog returned an inconsistent key");
        }
        try (var first = blobs.open(candidate.id()); var second = blobs.open(winner.blob().id())) {
            byte[] a = new byte[8192], b = new byte[8192];
            long count = 0;
            while (true) {
                int n = first.readNBytes(a, 0, a.length);
                int m = second.readNBytes(b, 0, b.length);
                if (n != m || !Arrays.equals(a, 0, n, b, 0, m)) {
                    throw new StorageException("Content collision or corrupt existing blob");
                }
                if (n == 0) break;
                if (n > candidate.size() - count) throw new StorageException("Content exceeds descriptor size");
                count += n;
            }
            if (count != candidate.size()) throw new StorageException("Content size mismatch");
        }
    }

}
