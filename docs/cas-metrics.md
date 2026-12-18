# CAS runtime metrics (initial instrumentation)

Micrometer core 1.15.12 is isolated in the composed runtime module. Service
exposes an immutable upload capacity snapshot without a Micrometer dependency.
The runtime owns a SimpleMeterRegistry or optional PrometheusMeterRegistry and closes it after storage drain.
Instrumentation failures must not alter storage operation results.

Meters:
- riddler.cas.upload.duration (success/failure/rejected; p50/p95/p99)
- riddler.cas.upload.bytes (logical successfully acknowledged bytes)
- riddler.cas.upload.active
- riddler.cas.upload.reserved.bytes (worst-case admitted candidate capacity)
- riddler.cas.cleanup.duration
- riddler.cas.cleanup.attempts (completed/pinned/failed)

No identifiers or filenames in tags. By default these are local in-memory measurements. Lost successful publication responses count as failed
client operations. Reserved capacity is not actual disk occupancy. Cleanup
attempts are not unique blobs or backlog size. Download, deduplication and database instrumentation are described below; authenticated remote export remains future work. No Spring or global registry.

## Internal stage instrumentation

The core CasTelemetry port has fixed stage/outcome enums and a no-op default.
The runtime registry records candidate writes, byte comparison, DB reads,
DB mutations and advisory lock acquisition time (including statement setup).
Successful new publications and verified attachments are separately counted
by timer counts; their ratio estimates acknowledged internal deduplication hits.
Retry and ambiguous response outcomes are not counted as successful publications.
DB timings include connection acquisition and transaction overhead; lock timing
is not pure server-side wait time. See subsequent sections for download metrics and local export.

## Download instrumentation

Download bytes count bytes read through the storage stream, recorded once when
close succeeds. Duration measures open through successful close, including
consumer pacing. EOF, close without observed EOF, and failure are distinct;
close without EOF does not necessarily mean a truncated HTTP response. Skipped
bytes are not delivered bytes. A failed close retains the underlying lease and
can be retried. No network delivery guarantee is implied. Local export is optional as described below.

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

## Remote reconciliation metrics (phase 6)

The CAS-S3 runtime independently instruments the periodic CLEANED-generation
sweep:
- riddler.cas.reconciliation.duration
- riddler.cas.reconciliation.attempts (completed/failed)
- riddler.cas.reconciliation.run.failures

A completed attempt means an acknowledged delete call, not necessarily a
previously present object or reclaimed bytes. Batch duration includes catalog
access and remote calls; it is not backlog size. No tenant or blob identifiers
are tags. CI #104 passed instrumentation regression coverage. Sustained sweep
cost and backlog measurement remain open. Local CAS does not schedule this worker.


## JVM and HTTP observations

When Prometheus export is enabled, the composed runtime registers JVM
memory, GC, thread and processor metrics using Micrometer binders. The GC
binder is explicitly closed during shutdown. The server observes HTTP
requests through a framework-free telemetry port with fixed operation and
status categories, using the matched route rather than the raw URL.
No filenames, headers, tenant identifiers or file identifiers are tags.
HTTP handler completion is not proof of response delivery.

The runtime owns the telemetry registry; consumers borrow the sink.
Repeated restart tests cover registry use, metrics listener reuse, database
session release and the local cleanup worker. Backlog, pool occupancy and
remote export remain unqualified. Do not expose the diagnostic listener
through the public reverse proxy.
