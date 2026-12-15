# CAS PostgreSQL performance review

The phase 4 catalog already has the primary content key (tenant, checksum,
size), generation identity indexes, reference lookup by tenant/blob, and
partial indexes for PENDING operations, PUBLISHED listing and RETIRED cleanup.
The visible file queries now explicitly constrain operation state to PUBLISHED.
This is logically redundant with the reference foreign key and receipt check,
but makes the predicate of the existing partial listing index explicit to the
planner. No new index or migration is introduced without measurements.

A PostgreSQL 17 integration diagnostic prints EXPLAIN ANALYZE BUFFERS for
cleanup, pending recovery and a representative visible list query using
100 catalog operations. The list diagnostic omits the blob descriptor join,
so it is not an exact production plan. Small fixtures can legitimately favor
sequential scans; no timing or index-choice assertion is imposed.

The global transaction advisory lock is retained: reserve, publish, attach,
abandon, detach and cleanup acknowledgement remain serialized at the catalog
boundary. Removing this lock requires a replacement protocol for same-key
publication and last-reference retirement. Current baseline does not isolate
database lock wait from coordinator, fsync or runner variance. The diagnostic
prints an idle waiter count only, not a contention measurement. A representative
concurrent workload and lock-wait instrumentation are still required before
making a database-lock optimization decision.

Next: bounded recovery pages, then measured before/after comparison and
contention instrumentation. No speedup claimed.
