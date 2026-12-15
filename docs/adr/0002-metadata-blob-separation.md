# ADR 0002: Separate logical metadata from immutable binary content

Status: Accepted design; contracts introduced, runtime migration pending.

## Decision

Introduce MetadataRepository and BlobStore as independent core ports. FileMetadata
references an opaque BlobId and integrity descriptor. Keep FileStorage and FileRecord
as the existing compatibility boundary until the new coordinator is proven. Blob IDs
are random for phase 3; content addressing and shared references are phase 4.

## Consistency protocol (required before enabling composed storage)

The target coordinator must persist an upload intent with allocated file and blob IDs
before writing content. The intent must be durable and independent of temporary
process state. Write immutable content, verify its descriptor, then atomically publish
logical metadata and complete the intent in the metadata transaction. Readers see
only published files. If a call fails with an uncertain outcome, reconcile by identity;
do not blindly delete a possibly referenced blob.

Deletion must atomically hide logical metadata and persist a cleanup intent, then
remove physical content after existing readers have been accounted for. Cleanup is
idempotent and retryable. Recovery must distinguish in-progress writes from abandoned
operations using explicit ownership/fencing or an enforced single-writer deployment.
Never garbage-collect on age alone while a writer may still be active.

These intent and reader coordination contracts are not implemented by the initial
ports. No production coordinator or cross-store atomicity is claimed yet.

## Migration and validation

1. Introduce the core ports and compatibility mapping.
2. Define durable operation journal and atomic metadata transitions.
3. Build isolated adapters and reusable contract tests.
4. Implement coordinator with failure injection, restart/recovery and race tests.
5. Introduce opt-in deployment profile and explicit legacy data migration/verification.
6. Retain existing providers and public REST contract during migration.

No automatic destructive migration and no shared-blob deduplication in phase 3.
