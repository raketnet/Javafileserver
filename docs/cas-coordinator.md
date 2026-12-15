# Deduplication coordinator (not registered)

DeduplicationCoordinator is a single-tenant FileStorage facade. It owns the
namespace exclusively, reserves a fresh candidate before writing, streams with
the upload limit, finds the tenant content address, compares full bytes using
bounded buffers, and atomically publishes or attaches through the repository.
The coordinator monitor pins the compared generation against local retirement
and cleanup until attachment returns; the repository additionally checks exact
generation identity. No transaction spans byte I/O.

Ambiguous failures conditionally abandon only pending operations; published
receipts and references remain intact. Physical cleanup is deferred to explicit
retryCleanup or startup recovery. Delete retires only the last reference.
Downloads retain reader leases by physical UUID across logical file deletion;
cleanup skips pinned generations. Shutdown rejects active streams and retains
ownership on adapter close failure.

The coordinator is not wired into ServiceLoader. Startup staging recovery and
persistent namespace/tenant binding must be enforced by the future composition
provider. Do not mix phase 3 and CAS roots, or run multiple coordinators on one
namespace. The initial implementation serializes uploads and metadata operations.
Cleanup is explicit, not scheduled. Startup recovers only the configured tenant;
a future multi-tenant deployment requires a namespace-wide recovery design.
No authorization or distributed fencing is implemented.

Integration tests use real PostgreSQL and local filesystem adapters to cover
shared references, physical reader protection, restart cleanup, empty content
and corrupted existing content. Fault injection and multi-threaded tests follow.
