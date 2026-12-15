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

## Exclusive ownership

StorageOwnership is a core lifecycle port. FilesystemStorageOwnership uses a stable
local lock file and an exclusive OS file lock. The coordinator overload accepts an
already acquired ownership token and retains it until successful adapter shutdown;
active reader leases prevent close. Startup failures leave ownership and adapters
with the caller. The legacy overload remains for externally managed ownership and
test doubles. The lock is cooperative, not protection against external modification.
Never delete the lock file. A single dedicated root must be used by every coordinator
for that metadata namespace. A local root lock alone cannot prevent two different
hosts or two different roots from using the same PostgreSQL metadata namespace;
that deployment binding must be enforced before runtime activation. On adapter close
failure the lock is intentionally retained until process termination. No distributed
fencing or automatic failover is provided.

## Cross-adapter integration tests

The dedicated riddler-integration-tests reactor module depends on real adapters
only in test scope. ComposedStorageTest runs the shared FileStorage contract against
PostgreSQL 17 (Testcontainers) and a temporary filesystem root. Additional tests
reopen both adapters after seeding interrupted operations, check staging recovery,
and execute a delete from another thread while a download and ownership are held.
The test fixture assumes a dedicated database and root; it does not establish a
production namespace binding or simulate a power loss. Runtime remains disabled.
