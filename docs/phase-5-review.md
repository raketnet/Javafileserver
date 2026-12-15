# Phase 5 final review

Scope: experimental single-host CAS, compared with phase 4 master 4cb41f1.
Latest verified functional CI before this review: #72; admission sweep and mixed
benchmark completed successfully. Review commit must pass CI before merge.

## Architecture and invariants

- Core and SPI remain independent of Micrometer/Prometheus. Service owns
  admission, leases, recovery and publication; composed runtime owns exporters.
  Added ArchUnit rule prevents telemetry implementation dependencies outside
  composition. No new plugin-to-plugin dependency.
- Upload permit covers reservation, candidate streaming, publication and
  compensation. Active generation is pinned across byte comparison; attach
  rechecks exact identity. Retired generations are never reused.
- Shutdown stops admission and drains leases before releasing ownership.
  Failed adapter close retains ownership. Local exporter is stopped before drain.
- Paged startup recovery and periodic cleanup bound each query, not total
  startup duration or total disk consumption.
- Test coverage includes admission, drain, reader-close failure, recovery,
  concurrent uploads, query plans, exporter HTTP and mixed workload smoke.

## Deferred risks and work

- Global DB mutation lock and coordinator monitor remain; cleanup and metadata
  can contend. Drain deadline does not bound monitor entry or adapter close.
- Metrics are best effort; successful publication counters do not resolve
  unknown client outcomes. Download counters measure stream reads, not network
  delivery. Export is unauthenticated loopback only; do not proxy publicly.
- No sustained disk quota, open-loop saturation, cold-read, HTTP performance,
  power-loss or distributed fencing qualification. Benchmark data is exploratory.
- Caffeine deferred: low median metadata latency, no evidence of net benefit
  sufficient to justify cache invalidation complexity.
- No auth, distributed ownership, or production-ready deployment claim.
- Before adding remote blob adapter, review BlobStore durability and ownership
  contracts, unknown remote write/delete outcomes and retry semantics.

Merge gate: full Maven verify and packaged smoke on reviewed head; explicit
merge after verification. No change to production defaults.
