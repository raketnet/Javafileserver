# Phase 4 architecture review

Reviewed CAS coordinator, catalog SQL, periodic collector, namespace binding and
offline migration. The core ports remain infrastructure-independent; provider
composition owns the runtime worker. The existing coordinator monitor and
database-wide advisory lock are intentionally conservative. No distributed
physical ownership is claimed.

## Corrections

- Periodic cleanup used a full backlog query and a cursor that reset when the
  previous entry had been removed. This could repeatedly favor low UUIDs under
  sustained load. Use bounded PostgreSQL keyset pages, advancing from the last
  inspected UUID even when it no longer exists. Wrap after reaching the end.
- Coordinator shutdown marked itself closed before closing adapters and could
  report success on a second close after the first failed. Retain the failure
  and fail subsequent close calls rather than silently claiming success.

## Remaining review gates

- Regression tests now cover deleted keyset cursors, tenant filtering, failed
  shutdown and failed stream close. CI #49 verified the new tests.
- ArchUnit checks internal collaborator visibility; packaged smoke checks all
  four provider descriptors. CI #49 verified the rules and smoke test.
- Startup recovery still materializes entire pending lists; size and monitor
  the backlog before production. A blocked upload can delay other coordinator
  operations including maintenance.
- Extracted package-private content verification, reader leases, upload publication
  and cleanup collaborators. The coordinator monitor remains the single consistency
  boundary; no new public API or independent mutation locks.
- Permanent receipts and physical tombstones need an explicit retention design.
- No client idempotency, authentication, distributed fencing, actual network
  partition/power-loss qualification or coordinated restore validation.
- Offline migration is copy/verify, not automatic cutover. Source snapshot
  constructors may perform recovery. Audit all inventories before cutover.

This is an experimental single-host storage profile, not a production readiness
approval. Merged in PR #3; post-merge CI #51 passed. Remaining operational limitations carry into subsequent phases.
