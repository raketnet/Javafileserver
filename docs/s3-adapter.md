# Experimental S3 BlobStore

The standalone adapter owns an injected AWS SDK S3Client after successful
construction. It is not wired into CAS or the executable server. Requires
a dedicated unversioned bucket/prefix, trusted staging directory and
externally coordinated exclusive ownership. Caller owns upload input and
closes downloads. Coordinate client closure with active operations.

Uploads stage to disk, limit bytes with UploadPolicy, compute SHA-256,
and submit replayable conditional single PUT with explicit SHA-256.
No unconditional fallback, multipart or whole-file heap buffering.
Concurrent staging slots bound active staging to maxConcurrent * maxBytes,
not total disk usage: failed cleanup/crashes can leave files. No automatic
staging recovery yet. S3 errors propagate as IOException; a write or delete
failure can be ambiguous. Find rehashes actual remote bytes, never trusts ETag.
HEAD then DELETE reports observed prior existence under exclusive ownership;
it is not a distributed atomic test-and-delete. Only recognized missing
errors map to absence; HEAD may not distinguish missing bucket from missing
object, so namespace verification remains required before runtime activation.

CI #79 passed 20 two-writer conditional races against SeaweedFS 4.57.
Adapter checksum, streaming and deletion contract tests remain required.
Late PUT reconciliation and namespace ownership remain explicit blockers
to runtime CAS activation.
