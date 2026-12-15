# ADR 0003: Tenant-scoped content identity and shared immutable blobs

Status: Accepted and implemented in phase 4 (experimental single-host CAS). The initial implementation uses a global catalog mutation lock; finer-grained locking is evaluated in ADR 0004.

## Context and decision

Phase 3 has exactly one logical file per physical blob. Phase 4 introduces a
content catalog indexed by (tenant_id, SHA-256, byte_length). Keep random opaque
physical BlobId values: the content key is the address in the catalog, not a
reusable filesystem path. A new physical generation always gets a fresh UUID,
so a delayed cleanup cannot delete a later incarnation of the same content.

Use a separate opt-in provider/schema until migration and failure tests pass.
Do not reinterpret phase 3 cleanup intents as shared-blob cleanup intents.

Logical FileId, ContentKey and physical BlobId have distinct lifecycles.
Tenant identity is explicit in the new internal ports; a trusted deployment may
supply one configured tenant until phase 7. Never trust a client-supplied tenant
header or expose cross-tenant existence, hits or checksums as a deduplication oracle.
No cross-tenant deduplication. No claim of multi-tenant authorization yet.

## Proposed state model

- Upload reservation: operation ID, logical file ID, tenant, candidate blob ID.
- Candidate: durable immutable bytes, measured length and SHA-256.
- Content catalog: one active generation per tenant/content key.
- Logical reference: published metadata points to one active generation.
- Cleanup obligation: exact physical UUID, independent of logical file deletion.

Stream into a reserved candidate first. Verify measured content before catalog
publication. Within one database transaction, arbitrate the unique content key,
attach logical reference to the winning active generation, publish metadata,
and enqueue cleanup of any unused candidate. A hash match alone is insufficient:
length is part of the key; verify candidate and existing bytes for equality before
reuse (streaming comparison), rejecting corruption or collision. Comparison needs
a reader pin and a generation check at commit; retry if the catalog changed.
Do not hold a database transaction across client upload or full-byte comparison.

## Deletion and garbage collection

Use authoritative reference rows, not a separately updated application counter.
Lock catalog generation rows in a documented order during attach/detach/retire.
Deleting a file hides that logical reference atomically. When no references remain,
retire the generation and persist its physical cleanup obligation in the same
transaction. Retired generations are never reattached. A concurrent upload can
publish a new physical UUID for the same key. Cleanup operates only on retired
or unused physical UUIDs after all reader pins for that UUID have drained.

Initially serialize coordinator mutations under enforced phase 3 local ownership.
Reader pins are keyed by physical UUID, not logical file ID. Release only after
stream close. Recovery may discard in-memory pins only after exclusive ownership
is established. Distributed coordination and fencing remain out of scope.

## Recovery invariants

1. Every visible file references exactly one verified immutable active blob in its tenant.
2. An active referenced generation cannot be physically deleted.
3. Every non-catalog candidate is either reserved or has durable cleanup intent.
4. Unknown database commit outcome is reconciled by operation ID before compensation.
5. Cleanup is idempotent and acknowledges physical absence last.
6. No physical UUID is reused, including after last-reference deletion.
7. No deduplication or reference lookup across tenant boundaries.
8. Recovery never relies solely on age or exception type.

## Alternatives

Direct hash filenames simplify addressing but create ABA/deletion hazards when
content is recreated. Keeping opaque generation IDs avoids this. Mutable reference
counters alone risk drift; reference rows are authoritative, with indexed queries.
Pre-hashing client streams would require replay or buffering; durable candidates
keep upload single-pass at the cost of temporary duplicate bytes.

## Implementation gates

1. Typed content key and tenant identity, shared-reference contracts.
2. Additive catalog, reference and journal schema with transactional tests.
3. Candidate publication, byte comparison and ambiguity reconciliation.
4. Physical reader pins, retirement and garbage collection.
5. Tenant isolation and concurrent attach/detach/recreate tests, failure injection.
6. Offline copy/verification from phase 3, HTTP compatibility and review.

Tests must cover identical payloads within/across tenants, zero-byte files, collisions
using controlled test doubles, corrupt existing blobs, lost commit responses,
two simultaneous candidates, last-reference deletion racing attach, active readers
across logical files, retry after physical deletion, restart recovery, and migration.
No runtime activation or destructive schema conversion before these gates pass.
