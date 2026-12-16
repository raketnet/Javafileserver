# Experimental S3 BlobStore

The adapter owns an injected AWS SDK S3Client after successful construction.
The opt-in CAS-S3 provider composes it with the existing CAS engine; it does
not change the default filesystem profile. Requires a dedicated unversioned
bucket/prefix, trusted staging directory and externally coordinated exclusive
ownership. Caller owns upload input and closes downloads. Coordinate client
closure with active operations.

Uploads stage to disk, limit bytes with UploadPolicy, compute SHA-256 and
submit replayable conditional single PUT with explicit SHA-256. No unconditional
fallback, multipart or whole-file heap buffering. Concurrent staging slots bound
active staging to maxConcurrent * maxBytes, not total disk usage. Failed stage
deletion latches upload rejection until restart; already admitted work may
finish. Exclusive startup recovery removes abandoned regular staging files.
Investigate unexpected entries or filesystem errors rather than bypass recovery.

S3 errors propagate as IOException; a write or delete failure can be ambiguous.
Find rehashes actual remote bytes, never trusts ETag. HEAD then DELETE reports
observed prior existence under exclusive ownership; it is not a distributed
atomic test-and-delete. Only recognized missing errors map to absence; HEAD may
not distinguish missing bucket from missing object. CAS-S3 verifies namespace
and bucket versioning before opening the adapter.

CI #104 passed shared contract tests, conditional-write races, incorrect
checksum rejection, staging failure/recovery, namespace and error tests against
real SeaweedFS 4.57 or deterministic fault doubles as appropriate. Remote CAS
reconciles permanently retained CLEANED identities periodically. Actual network
partitions and multi-host ownership remain unqualified. See [runtime setup](cas-s3-runtime.md)
and [remote recovery](s3-remote-recovery.md).
