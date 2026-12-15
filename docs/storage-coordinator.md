# Storage coordinator

StorageCoordinator implements the existing FileStorage compatibility port and depends
only on the new core ports. Startup abandons pending uploads and retries cleanup;
published metadata is never removed by upload recovery. Upload reserves identities
before writing content. Publication is atomic within metadata. Compensation uses a
conditional abandon transition, never a blind blob delete. A failed publication
response may still represent a committed file.

Delete hides metadata before removing bytes. Open streams hold in-process reader
leases; the last successful close may trigger cleanup. Failed cleanup remains durable
and retryable. Shutdown refuses to close adapters while readers remain.

This first implementation serializes coordinator operations, including uploads,
to simplify state transitions. Download reads occur outside the monitor. It is not
a throughput-optimized implementation. External exclusive ownership must be held
through startup, operation and shutdown; no runtime provider is registered yet.
The filesystem staging cleanup is also a responsibility of the exclusive startup
sequence.

## Failure-injection coverage

StorageCoordinatorTest uses stateful in-memory doubles to simulate failed and
ambiguous reservations, publication before/after commit, blob publication response
loss, physical deletion failure, cleanup acknowledgement failure, interrupted and
oversized uploads, startup reconciliation and overlapping reader leases. Reopening
the coordinator retains the doubles' state to model persisted operations, not an
actual process crash. These tests complement the PostgreSQL and filesystem adapter
tests; real cross-adapter restart, thread races and ownership enforcement remain
required before runtime activation.
