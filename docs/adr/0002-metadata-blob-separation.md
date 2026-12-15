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

The core now defines UploadIntent, CleanupIntent, OperationJournal and
TransactionalMetadataRepository. Journal mutations and metadata publication must
share a transaction boundary. Persistence and reader coordination remain to be
implemented; no cross-store atomicity is claimed.

## Migration and validation

1. Introduce the core ports and compatibility mapping.
2. Define durable operation journal and atomic metadata transitions.
3. Build isolated adapters and reusable contract tests.
4. Implement coordinator with failure injection, restart/recovery and race tests.
5. Introduce opt-in deployment profile and explicit legacy data migration/verification.
6. Retain existing providers and public REST contract during migration.

No automatic destructive migration and no shared-blob deduplication in phase 3.

## Phase 3 state transitions

```mermaid
stateDiagram-v2
    [*] --> UploadPending: reserve identities
    UploadPending --> Published: blob durable / publish atomically
    UploadPending --> CleanupPending: abandon atomically
    Published --> CleanupPending: hide metadata atomically
    CleanupPending --> [*]: physical absence confirmed / acknowledge
```

Only Published is visible through find/list. A failed or interrupted mutation is
reconciled by file identity; no compensation based solely on an exception.
A pending upload is abandoned during exclusive startup recovery rather than
automatically published, even if its blob exists. A published file survives recovery.
Cleanup is retried until the physical blob is absent. Acknowledgement occurs last.
Phase 3 has exclusive blob ownership: no shared references or deduplication.
The coordinator must allocate fresh UUIDs and must not reuse identities.

Single-writer means one active coordinator (including recovery and maintenance)
for a metadata/blob pair, not one HTTP request at a time. Exclusive ownership
must be enforced, not merely documented, before enabling the composed profile.
In-process reader leases must prevent physical deletion until open streams close.
A process restart may release these leases only when exclusive ownership is proven.
Direct metadata insert/remove are prohibited on the transactional port.
