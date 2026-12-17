# Riddler roadmap

Goal: lightweight modular Java content storage engine for embedded, standalone and distributed environments.

1. Foundation and reliability (completed; CI verified).
2. Clean architecture and plugin foundation (completed; merged): service layer, SPI, registry, existing provider adapters, shared contract tests, Testcontainers, architecture checks.
3. Separate metadata and blob storage (completed; merged): composed experimental single-host provider, durable journal, namespace binding and offline migration.
4. Content-addressable storage and tenant-scoped deduplication (completed; merged, CI #49 and #51).
5. Storage consistency, streaming and performance (completed; merged PR #4, post-merge CI #76; [review](phase-5-review.md)).
6. S3-compatible storage adapter (completed; merged PR #5, post-merge CI #109 passed; experimental single-host scope; [phase plan](phase-6-plan.md), [review](phase-6-review.md), [benchmarks](phase-6-performance-results.md)).
7. Security and authorization (completed; merged PR #6, post-merge CI #130 passed; experimental scope; [phase plan](phase-7-plan.md), [review](phase-7-review.md)).
8. Content processing extensions (completed and merged PR #8; experimental scope; [phase plan](phase-8-plan.md), [ADR](adr/0007-content-processing.md)).
9. Performance and production-readiness assessment ([plan](phase-9-plan.md)); establish measured baselines and operational gates before new features.
10. Versioning and lifecycle (deferred pending phase 9 findings).
11. Advanced API and Java SDK (evaluate tus and range requests).
12. Production activation and remaining qualification.

Tests, documentation and security checks are continuous. Candidate dependencies require
license, compatibility and maintenance review before adoption. No Spring; Java 21 baseline.
