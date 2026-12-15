# Bounded CAS recovery

Startup runs under exclusive namespace ownership before serving requests or
starting periodic maintenance. Pending operations are fetched in ascending
operation UUID pages of 256. Each is conditionally abandoned, then the cursor
advances. All pending pages are processed before cleanup begins. Retired
physical UUIDs are processed in pages of 256; delete precedes acknowledgement.
Explicit retryCleanup also pages and skips reader pins. A failure propagates,
leaving the durable journal available for retry or restart. The periodic worker
continues to use its existing rotating keyset cursor and configured batch size.

This bounds journal materialization per query, not total recovery duration,
database size, or accumulated disk consumption. The startup path still drains
the entire tenant backlog before serving traffic. No receipt/tombstone pruning,
age-based candidate deletion, or distributed ownership is introduced. Existing
full-list repository methods remain for diagnostics and compatibility.

A real PostgreSQL integration test seeds more than one page of pending
operations and checks recovery does not touch another tenant or published data.
