# ADR 0005 — Remote immutable blob storage

Status: implemented for experimental single-host CAS-S3; CI #104 and Maven scan verified; PR #5 merge pending. Not a production approval.

## Context

BlobStore publishes immutable content under a caller-supplied physical UUID.
SharedContentRepository is authoritative for logical references, candidate
reservations and retirement. The current coordinator assumes exclusive
ownership, strong visibility and reliable cleanup of exact generations.
Remote storage adds uncertain operation completion and separate failure domains.

## Decision

Use an independent riddler-storage-s3 adapter behind BlobStore. Evaluate AWS
SDK for Java v2 and SeaweedFS as a development/test backend. SDK dependencies
must not leak into core, SPI, service or HTTP controllers. Reuse CAS rather
than implementing a second deduplication engine.

- Dedicated bucket/prefix with opaque generation UUID keys, not filenames,
  hashes or logical IDs. Bind database namespace and remote namespace
  explicitly; reject mismatches. Disable external writers and lifecycle
  rules that can delete live objects. Initially require unversioned bucket.
- Use atomic conditional PutObject (If-None-Match: *). A HEAD followed by
  unconditional PUT is not safe. Require tests with two competing writers.
  Treat 409/412 as conflicts, never retry with an unconditional overwrite.
- First implementation: bounded local staging for unknown input length,
  calculate SHA-256 and exact length during staging, then upload a replayable
  body using conditional single PUT. No whole-file heap buffering.
  Bound active staging by admission limits; recover abandoned stages under ownership and fail closed on cleanup failure. This is not a filesystem quota.
  Multipart is deferred until conditional completion and abort/recovery tests.
- ETag is not SHA-256. Store explicit digest metadata and verify the backend's
  integrity-check capability. The descriptor must represent actual bytes;
  find rehashes actual downloaded content rather than trusting metadata. Do not silently weaken existing semantics.
- Distinguish authoritative missing from authentication, timeout, transport,
  or server failures. Never convert uncertain outcome into absence.
  Close HTTP response streams and SDK clients deterministically.
- An acknowledged remote deletion and subsequent absence alone do not prove
  that an earlier timed-out PUT cannot complete later. Before CAS activation,
  design durable reconciliation of late writes, retained tombstones and
  restart behavior. Avoid any claim of exactly-once remote operations.
- Local filesystem lock protects only cooperating processes sharing that
  lock root. It does not fence another host against a remote bucket.
  Phase 6 remains restricted to an explicitly provisioned single active
  coordinator. No distributed failover until a real ownership/fencing design.
- Endpoint, region, credentials, bucket and prefix are trusted configuration.
  No credential logging, public bucket, or arbitrary request-controlled URL.
  Local HTTP permitted only for explicit development/test configuration.

## Implementation evidence

CI #93 verified conditional create races and rejection of incorrect SHA-256
against SeaweedFS 4.57. CI #95 verified fail-closed bucket versioning policy.
CI #99 verified the latest staging failure, worker shutdown and separate
reconciliation metrics changes. The database, local remote-binding directory
and remote marker share a namespace UUID; database tenant binding is verified.
CLEANED generation identities are permanently retained and swept periodically.
The migration CLI preserves logical records via a separate offline snapshot.
The benchmark measured 7,200 successful uploads in 72 scenarios; no production
capacity claim. See the phase 6 review for outstanding qualification gates.

## Alternatives

Direct MinIO-specific APIs or provider-specific CAS engines add coupling.
An S3 adapter keeps the protocol boundary generic, but compatibility is
empirical. A distributed coordinator is a separate design problem.

## Acceptance

Real SeaweedFS container tests with pinned image; conditional create races,
read integrity, idempotent deletion, unknown outcomes and failure injection;
namespace mismatch and ownership tests. Test against any other supported
backend before claiming compatibility. No production deployment until security,
backup/recovery and failure qualification gates are met.

References:
- https://docs.aws.amazon.com/AmazonS3/latest/API/API_PutObject.html
- https://docs.aws.amazon.com/AmazonS3/latest/userguide/conditional-writes.html
- https://github.com/seaweedfs/seaweedfs/wiki/S3-Conditional-Operations
