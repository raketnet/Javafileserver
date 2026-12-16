# Riddler roadmap

Goal: lightweight modular Java content storage engine for embedded, standalone and distributed environments.

1. Foundation and reliability (completed; CI verified).
2. Clean architecture and plugin foundation (completed; merged): service layer, SPI, registry, existing provider adapters, shared contract tests, Testcontainers, architecture checks.
3. Separate metadata and blob storage (completed; merged): composed experimental single-host provider, durable journal, namespace binding and offline migration.
4. Content-addressable storage and tenant-scoped deduplication (completed; merged, CI #49 and #51).
5. Storage consistency, streaming and performance (completed; merged PR #4, post-merge CI #76; [review](phase-5-review.md)).
6. S3-compatible storage adapter (completed; merged PR #5, post-merge CI #109 passed; experimental single-host scope; [phase plan](phase-6-plan.md), [review](phase-6-review.md), [benchmarks](phase-6-performance-results.md)).
7. Security and authorization (implemented and regression verified in CI #127; final dependency rescan and merge review pending; [phase plan](phase-7-plan.md), [review](phase-7-review.md)).
8. Content processing extensions (evaluate Tika and ClamAV).
9. Versioning and lifecycle.
10. Advanced API and Java SDK (evaluate tus and range requests).
11. Benchmark and quality gates.
12. Production readiness.

Tests, documentation and security checks are continuous. Candidate dependencies require
license, compatibility and maintenance review before adoption. No Spring; Java 21 baseline.
