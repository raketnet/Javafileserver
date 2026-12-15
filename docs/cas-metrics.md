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

## Internal stage instrumentation

The core CasTelemetry port has fixed stage/outcome enums and a no-op default.
The runtime registry records candidate writes, byte comparison, DB reads,
DB mutations and advisory lock acquisition time (including statement setup).
Successful new publications and verified attachments are separately counted
by timer counts; their ratio estimates acknowledged internal deduplication hits.
Retry and ambiguous response outcomes are not counted as successful publications.
DB timings include connection acquisition and transaction overhead; lock timing
is not pure server-side wait time. No HTTP exporter or download metrics yet.

## Download instrumentation

Download bytes count bytes read through the storage stream, recorded once when
close succeeds. Duration measures open through successful close, including
consumer pacing. EOF, close without observed EOF, and failure are distinct;
close without EOF does not necessarily mean a truncated HTTP response. Skipped
bytes are not delivered bytes. A failed close retains the underlying lease and
can be retried. No network delivery guarantee is implied. Export is deferred.

## Optional Prometheus export

Set CAS_METRICS_PORT=9091 to enable an independent listener at
http://127.0.0.1:9091/metrics. Default 0 disables export and retains the simple
registry. The listener binds IPv4 loopback only, serves GET /metrics, and
stops before storage drain and registry shutdown. Port bind failure prevents
startup. No remote bind setting, authentication or TLS is provided; local
processes can read aggregate operational data. Do not proxy it publicly.
The JDK HTTP server provides a minimal local diagnostic endpoint, not a
production monitoring gateway. Percentiles are local estimates; aggregated
histogram configuration remains future work.
