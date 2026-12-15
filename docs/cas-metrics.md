# CAS runtime metrics (initial instrumentation)

Micrometer core 1.15.12 is isolated in the composed runtime module. Service
exposes an immutable upload capacity snapshot without a Micrometer dependency.
The runtime owns a SimpleMeterRegistry and closes it after storage drain.
Instrumentation failures must not alter storage operation results.

Meters:
- riddler.cas.upload.duration (success/failure/rejected; p50/p95/p99)
- riddler.cas.upload.bytes (logical successfully acknowledged bytes)
- riddler.cas.upload.active
- riddler.cas.upload.reserved.bytes (worst-case admitted candidate capacity)
- riddler.cas.cleanup.duration
- riddler.cas.cleanup.attempts (completed/pinned/failed)

No identifiers or filenames in tags. These are local in-memory measurements,
not an exported endpoint. Lost successful publication responses count as failed
client operations. Reserved capacity is not actual disk occupancy. Cleanup
attempts are not unique blobs or backlog size. Download, deduplication outcome,
database/lock wait instrumentation and an authenticated exporter are subsequent
work. No Spring or global registry.
