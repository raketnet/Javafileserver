# Phase 3 review

Review scope: composed provider, coordinator, ownership, namespace, migration,
HTTP lifecycle and module boundaries. Existing CI #28 passed; newer runtime
coverage and this review patch require CI confirmation.

## Corrected
- Avoid opening another lock channel for the same canonical root in this JVM:
  on some systems closing any channel on the lock file can release process locks.
  Regression test combines same-JVM rejection with an independent process.
- Retry migration validates both source and destination bytes, not just target.
- Recheck ownership before publication, compensation and physical cleanup.
- Server close no longer releases storage after failed HTTP shutdown; failed
  reader drain can be retried.

## Remaining constraints
- Composed is experimental single-host storage, not distributed fencing.
  Cloned namespace markers and externally modified roots are unsupported.
- Coordinator serializes uploads and metadata operations; optimize after measuring.
- Startup cleanup is fail-closed; cleanup retry is explicit, not scheduled.
- FileStorage download metadata/open are separate operations; concurrent delete
  can yield not-found, but IDs are not reused during ordinary operation.
- Ambiguous successful upload may return an error to clients; no exactly-once API.
- Migration requires offline snapshots and separate inventory auditing of orphans.
- No power-loss qualification, security boundary, remote failover or production SLA.
- The legacy PostgreSQL adapter buffers bytea and can hold a connection during read.
- A full crash-process and power-loss campaign remains outstanding.

Do not introduce shared blob references until the deletion and recovery protocol
has been revised for reference tracking and tested under concurrent operations.
