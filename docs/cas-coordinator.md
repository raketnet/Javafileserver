# Deduplication coordinator

DeduplicationCoordinator is a single-tenant FileStorage facade. It owns the
namespace exclusively, reserves a fresh candidate before writing, streams with
the upload limit, finds the tenant content address, compares full bytes using
bounded buffers, and atomically publishes or attaches through the repository.
The coordinator monitor protects acquisition of a physical reader lease on the
observed active generation. Full-byte comparison runs outside that monitor.
Retirement can proceed, but cleanup must skip the leased generation. Attachment
rechecks exact active generation identity under the monitor and repository
transaction; a changed generation causes retry, never resurrection. No transaction spans byte I/O.

Ambiguous failures conditionally abandon only pending operations; published
receipts and references remain intact. Physical cleanup is deferred to explicit
retryCleanup or startup recovery. Delete retires only the last reference.
Downloads retain reader leases by physical UUID across logical file deletion;
cleanup skips pinned generations. Shutdown rejects active streams and retains
ownership on adapter close failure.

The experimental CAS provider wires the coordinator through ServiceLoader and
verifies persistent namespace/tenant binding before staging and journal recovery. Do not mix phase 3 and CAS roots, or run multiple coordinators on one
namespace. Candidate streaming and deduplication comparison now run concurrently within
bounded upload admission; short catalog publication and cleanup operations remain serialized.
Cleanup is scheduled by the CAS provider and can also be invoked explicitly. Startup recovers only the configured tenant;
a future multi-tenant deployment requires a namespace-wide recovery design.
No authorization or distributed fencing is implemented.

Integration tests use real PostgreSQL and local filesystem adapters to cover
shared references, physical reader protection, restart cleanup, empty content
and corrupted existing content. Fault injection and multi-threaded tests follow.

## Concurrency regression coverage

Concurrent callers of one coordinator are tested with eight identical uploads,
asserting distinct logical IDs and one physical generation after cleanup. A delayed
reader pins a retired generation while a different thread deletes its last reference,
recreates the content and runs cleanup. Repeated cleanup after reader close must
preserve the replacement generation. Repository tests use separate connection pools
and synchronized start gates to race publication and last-reference detach/attach.
Both valid transaction orderings are accepted, with the same final invariants.
These are bounded regression scenarios, not throughput benchmarks or proof of
all possible schedules. Repository-only attachment tests assume byte verification
has already happened; physical ownership remains a coordinator requirement.

## Reference-aware deletion coverage

Additional integration scenarios verify multiple streams opened through different
logical references, idempotent stream close and logical deletion, tenant-scoped
physical generations and inaccessible foreign files, and durable cleanup after
an injected physical delete failure. The tenant test deliberately switches
exclusive owners sequentially; this does not authorize tenant switching in a
production namespace. The future provider must enforce persistent tenant binding.

## Periodic garbage collection

GarbageCollector owns a single scheduled executor, not the storage. The composition
root must start it after successful recovery and stop it before closing the
coordinator. Fixed delay prevents overlapping runs; failures are logged and retried.
Statistics count completed, pinned and failed attempts plus failed runs. The
coordinator cleanupBatch method serializes deletion with stream acquisition,
checks ownership, skips pinned generations and limits physical attempts per run.
A keyset cursor advances even when the previous generation has been deleted.
Periodic cleanup bounds both database pages and physical attempts. Startup recovery and explicit retryCleanup now use bounded 256-row keyset pages.
Recovery processes all pending uploads before physical cleanup; no live upload is abandoned. The CAS provider starts the scheduler after recovery.
Shutdown waits for in-flight work and reports timeout without releasing storage.

## Failure injection

Tests wrap the real repository and throw after successful reserve, publish-new,
attach and cleanup acknowledgement calls. This models lost responses, not an
actual network partition. Successful publication survives conditional abandon;
unknown reservations and durable unpublished candidates are recovered at startup.
Interrupted/oversized uploads never publish. A direct cleanupBatch regression
checks the public coordinator API, bounded attempts and physical reader pins.
A lost successful publication response can still cause the client to see an error;
there is no client idempotency key or exactly-once API guarantee.

## Internal service structure

The coordinator delegates bounded content verification to ContentVerifier,
physical reader accounting to ReaderLeaseManager, upload transitions to
UploadPublication and cleanup to CleanupProcessor. All collaborators are
package-private. The coordinator monitor still guards publication, acquisition,
retirement and cleanup; stream close releases leases using the same monitor.
No separate transaction or concurrency boundary is introduced.

## Phase 5 generation-pin regression

A latch blocks byte comparison of an existing generation while another caller
retires its last reference, attempts cleanup and publishes replacement content.
The old blob remains physically present until comparison releases its lease.
Attachment must retry against the replacement, leaving two logical references
and one physical blob after cleanup. The same reader accounting protects both
external downloads and internal verification streams. A failed stream close
retains its pin conservatively; restart under exclusive ownership is required
if the stream cannot be closed. Offline import remains serialized.
