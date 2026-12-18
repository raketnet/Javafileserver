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


### Phase 9.8 verification

Revision 9fdf00b6 passed full Maven CI (50254040417), Linux container
lifecycle (50254040376), REST CAS (50254040335), REST CAS-S3 (50254040329),
REST filesystem (50254040349) and both restore profiles (50254040519).
The last two workflows passed after retrying Maven Central HTTP 429 failures.

HTTP observations cover the Javalin handler lifecycle. The active gauge
counts admitted observations between before/after hooks, not open sockets
or outstanding network transfers. Timers expose count and cumulative
duration for 10 operation categories and 6 status classes (60 combinations);
they do not expose exact status codes or request-specific labels. Tests
cover mapped 400/500 responses, overlapping handlers, client disconnect,
bounded categories and registry scrape output. This is not a guarantee of
wire-level latency, transfer completion or instrumentation of every rejected
connection. HTTP histograms and latency SLOs remain unqualified.

Example PromQL (single local scrape target):

- Request rate: `sum(rate(riddler_http_request_duration_seconds_count[5m]))`
- Server error rate: `sum(rate(riddler_http_request_duration_seconds_count{status="server_error"}[5m]))`
- Mean handler duration: `sum(rate(riddler_http_request_duration_seconds_sum[5m])) / sum(rate(riddler_http_request_duration_seconds_count[5m]))`
- Active observations: `riddler_http_requests_active`

Keep export opt-in and loopback-only. Do not interpret absence of errors
during a zero-traffic window as a successful request rate. No new framework,
global registry, remote exposure or production SLA is introduced.

Additional regression tests at cb37a54 cover byte-identical 128 KiB streamed
responses, balanced active observations and exceptions from both telemetry
callbacks without changing successful or mapped-error HTTP responses.
CI verification of these additional cases is pending. The tests do not
establish network delivery timing or prove recovery from arbitrary sink
state corruption.
