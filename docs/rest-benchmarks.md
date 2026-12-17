# REST lifecycle workload

Run only against a disposable, isolated loopback server and namespace.
The initial k6 smoke workflow uses the packaged Java 21 server and the
filesystem development provider, four virtual users, fifty iterations each,
and 4 KiB / 1 MiB payloads. Normal functional CI runs separately.

```sh
BASE_URL=http://127.0.0.1:7070 FILE_BYTES=1048576 VUS=4 ITERATIONS=20 \
  k6 run --summary-export=rest.json benchmarks/rest/lifecycle.js
```

Each closed-loop iteration uploads unique synthetic content, validates metadata
and SHA-256, downloads and verifies bytes, lists a bounded page, deletes and
checks absence. Failures cause a nonzero run result. Cleanup is best effort;
destroy the disposable namespace after a run. Operation names are stable
rather than per-ID metric tags. Client fixture generation and checksum checks
are outside HTTP request timing but affect achieved lifecycle throughput.

Optional JWT_TOKEN supplies a trusted test token to requests; secured CAS and
CAS-S3 provisioning, tenant isolation tests, duplicate workloads, resource
sampling and sustained-load scenarios remain separate work. Do not expose
development mode or use production credentials. This is a closed-loop
correctness smoke, not an open-loop capacity or SLA measurement.

## CAS duplicate workloads

DUPLICATE_PERCENT accepts 0, 50 or 100. At 50 percent use an even iteration
count per worker. Setup holds one logical seed reference until teardown, so
repeated content remains eligible for deduplication even when other logical
references are deleted. Percentages describe payload selection, not measured
physical deduplication ratios. Unique fixtures use VU and iteration identifiers;
use a fresh namespace when comparing independent runs. The CAS smoke workflow
provisions disposable PostgreSQL 17 and local blob storage, runs six scenarios
and checks no logical references remain after each. It uses development mode;
JWT and CAS-S3 qualification remain open. Existing SignedCasHttpTest verifies
JWT authorization separately, not performance. Physical deduplication and GC
metrics still require separate verification.

## Continuous regression coverage

REST smoke workflows run for changes to storage, core, SPI, service, server,
security, reactor POMs and workload scripts on the phase branch and master,
and for relevant pull requests targeting master. Filesystem coverage increased
from five to fifty lifecycles per worker and payload size after an intermittent
concurrent metadata deletion failure. The targeted fix and concurrency unit test
are in 15dbd56; REST requalification is still required. Listing is weakly
consistent under concurrent mutations, not a transactional snapshot.

## Physical CAS correctness gate

The local CAS workflow now checks three identical uploads map to one active
catalog generation and verifies the actual blob bytes on disk. A distinct
payload maps to another generation. Deletion of one reference must leave the
shared generation readable by surviving references; deletion of the last
reference must retire the generation and eventually remove its physical file
and mark it CLEANED. This is a separate correctness probe, not a timed
benchmark. Retired duplicate candidates may exist temporarily until GC runs.
REST filesystem #3 and CAS #2 passed at 1256354, including 400 filesystem
lifecycles after the concurrent metadata deletion fix.

## Secured CAS workload

JwtBenchmarkMain is a test-source-only launcher using the existing package-local
ServerLifecycle composition seam, an ephemeral RSA key and real JWT signature
and authorization checks. It is not in the production executable JAR. The CI
job creates a separate disposable database and storage root, uses short-lived
signed tokens and checks missing token, foreign tenant and read-only write
rejection before running the same six k6 scenarios. Tokens are stored in a
private temporary directory outside uploaded artifacts. Static key resolution
excludes HTTPS/JWKS lookup latency; production TLS, issuer interoperability and
key rotation are not benchmarked. Physical deduplication gate #3 passed at
920f6a0; full/parser CI #255 also passed after dependency retries.

## Remote CAS-S3 smoke

The separate REST CAS-S3 workflow uses SeaweedFS 4.57 on loopback, PostgreSQL
17, isolated buckets, databases and staging roots for development and JWT
profiles. It reuses the same six workload combinations per security mode and
the test-only signed-token launcher. All lifecycle checks and logical cleanup
checks remain mandatory. The local physical-file probe is deliberately not
run against remote storage; remote object-level reclamation requires a
separate probe. No WAN, cloud provider, TLS/JWKS or distributed ownership
qualification is implied. Separate CI runners are not a controlled paired
performance comparison. CAS JWT smoke #4 passed at 5a1af43.

## Rate-aware correctness smoke and operation latency

The secured HTTP layer applies a shared 100 requests/second admission gate
with a burst of 200 requests. CI #5 at 14a684f failed two post-delete metadata
checks after consecutive short JWT scenarios; rate exhaustion is a plausible
cause, but the original failure output did not record status and cannot prove
it. Secured correctness smokes now pace each of four workers by 60 ms before
each measured request (nominal upper bound about 67 requests/s, excluding
setup/teardown). The gate and all expected-status assertions remain unchanged.
Failures now include HTTP status and k6 error code without response or token
contents. Per-operation Trend metrics record HTTP duration excluding pacing;
aggregate throughput includes pacing and must not be interpreted as maximum
capacity or directly compared with unpaced development smoke. Separate overload
qualification must measure 429 and recovery explicitly. Remote CAS-S3 smoke #1,
filesystem #6 and full/parser #257 passed at 14a684f.

## Secured admission overload gate

The local secured CAS workflow additionally offers 250 read requests/second
for eight seconds to an empty namespace with a fixed maximum of 16 load
workers. It requires successful reads and explicit HTTP 429 responses with
Retry-After: 1, no unexpected responses or dropped iterations, and five
successful recovery reads after a three-second quiet period. This verifies
admission and recovery, not maximum storage throughput. A load-generator
shortfall or unexpected 503 fails the gate rather than silently counting it
as rate limiting. No retry is performed within the offered workload.
The paced correctness smokes passed at 1070802 (filesystem #7, CAS #6,
CAS-S3 #2). The overload gate is new and requires CI verification.

## Sustained local CAS profile

The opt-in REST sustained local CAS workflow uses four workers, 600 lifecycles
per worker, 1 MiB synthetic payloads and 50% duplicate selection, with 100 ms
pacing before each of six measured requests. This implies at least six minutes
of per-worker request pacing, 2400 lifecycles and 14400 timed requests, plus
seed setup/teardown. This is a fixed-work correctness and resource observation
profile, not maximum throughput. A fixed 512 MiB server heap, JVM GC log,
1-second jstat heap/GC samples and Linux process CPU/RSS/thread/I/O samples
are retained with per-operation latency summaries and host information.
CPU and I/O counters are cumulative; process I/O excludes PostgreSQL and S3
and is not physical device throughput. Sampling overhead and shared runner
variability apply. No leak or capacity claim follows from a single short run.
Workflow can be manually dispatched after registration on the default branch.
Changes to the sustained workflow or sampler on the phase branch also trigger
qualification; ordinary code pushes do not launch the long-running benchmark.
Overload #7 passed at d7460a2: 999 accepted, 1002 limited, no unexpected or
dropped iterations, five recovery reads. The arrival scheduler delivered 2001
requests rather than the nominal 2000. All REST smoke profiles passed.

## Cursor end-to-end gate

Both CAS profiles now exercise real multipart uploads and cursor traversal in
isolated development and JWT namespaces. The probe checks exact ordered
metadata against OFFSET, deletes the cursor row, continues through remaining
pages, rejects malformed tokens/limits/offset, and cleans up all fixtures.
The JWT probe follows a quiet period to avoid contaminating admission tests.
This is correctness qualification, not an HTTP latency benchmark.

## REST pagination baseline

All four cursor probes passed at 4d370b1 (CAS #12, CAS-S3 #8); full/parser
#269 and filesystem #13 passed. New opt-in workflow seeds 1000 real files
through the isolated local CAS development API, then compares OFFSET and
known cursor at offsets 100 and 900. Each scenario alternates request order,
checks exact page contents, and records 100 samples per variant. Fixture
cursor construction and provisioning are outside timed requests. Disposable
storage and database are discarded with the job. This is a small end-to-end
baseline, not a million-row HTTP qualification or JWT capacity test.

REST pagination run #2 provisioned all 1000 files but failed the exact page
check before measurement using an externally reconstructed token. The cause
of the mismatch is not yet proven. The next harness uses only server-issued
cursors, verifies the preceding record against OFFSET, and reports mismatched
fixture IDs if the check fails. No correctness assertion is relaxed. Cursor
traversal is setup overhead and excluded from the custom timing trends.
Full/parser #271 and all three REST smoke profiles passed at dc1c347.

Run #3 at 694a702 failed the serialized page equality check, but diagnostics
showed all 20 expected and actual IDs in identical order. JSON object member
ordering is not part of the REST contract and stringify is order-sensitive.
The comparator now canonicalizes object keys recursively, preserving array
order, all field names and values. Self-checks reject changed metadata, missing
fields and reordered records. This tests the serialization-order hypothesis;
actual success remains to be verified. No production changes.

## Measured REST pagination results

Run 50059865390 at 523bb7b passed 400 timed requests; semantic JSON comparison
resolved the prior harness mismatch. Milliseconds (avg / median / p95 / p99 / max):

| Offset | OFFSET | Cursor |
| --- | --- | --- |
| 100 | 1.25 / 1.07 / 2.33 / 2.76 / 2.79 | 1.34 / 1.07 / 2.40 / 4.18 / 4.82 |
| 900 | 2.59 / 2.34 / 3.67 / 4.13 / 6.83 | 1.04 / 0.942 / 1.70 / 2.10 / 2.86 |

At offset 900 mean latency is 59.8% lower. At offset 100 there is no
clear benefit. Single VU, 1000 actual files, local development profile;
known cursor, setup excluded, no capacity or JWT SLA claim. Full/parser
#273 and filesystem #17, CAS #16, CAS-S3 #12 also passed.

## Database acquisition telemetry

The CAS catalog now observes DB_POOL_WAIT separately from DB_LOCK_WAIT,
DB_READ and DB_MUTATE. Acquisition includes Hikari connection checkout,
validation or creation, not only queue time. Existing read/mutation timers
include acquisition; do not sum overlapping stages. The existing bounded
stage/outcome metrics adapter exports the new timer without identifiers.
Pool size (10), transaction isolation and lock scope are unchanged.
Processing-job repository checkout is not covered by this new stage.
A regression test checks successful acquisition/lock/read/mutation counts;
concurrent measurement and failure-path qualification remain open.
