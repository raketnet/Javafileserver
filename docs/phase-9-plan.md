# Phase 9 — Performance and production readiness

## Objective
Measure the existing system before optimization. Preserve Java 21, Maven,
explicit composition, module boundaries and current security defaults.
Phase 8 is merged; experimental processing activation remains prohibited
until target-host gates are satisfied. Single-coordinator ownership remains
a deliberate constraint, not a distributed HA guarantee.

## Work packages

| Package | Deliverable |
| --- | --- |
| 9.1 | Architecture/debt inventory, current diagrams and reproducible baseline scope |
| 9.2 | Isolated JMH microbenchmarks, forked JVMs and allocation profiling |
| 9.3 | REST workload and latency/throughput measurements |
| 9.4 | PostgreSQL query plans and indexes, measured before/after changes |
| 9.5 | Storage throughput, memory and deduplication cost |
| 9.6 | Processing throughput and container startup overhead |
| 9.7 | Resilience, coordinated backups and restore drills |
| 9.8 | Deployment and observability validation |
| 9.9 | Reproducible report, regression gates and remaining activation blockers |

## Baseline protocol
Record commit, JVM, heap/GC, CPU, memory, OS, storage, database and runtime
versions, fixture seed, workload parameters and raw results. Separate cold
and warm runs, local and remote profiles, successful and failed requests.
Measure p50/p95/p99, successful throughput, errors, memory, allocation and
resource saturation. Use fixed seeds and repeat runs. Do not compare
different durability or authentication configurations as equivalent.

Investigate datasets up to one million logical references, concurrency up
to 100 clients and a 24-hour soak as capacity experiments, not promised
SLA targets. Start smaller and scale only on a provisioned test host.
Use disposable synthetic data, never production content or credentials.
Do not optimize without a reproducible baseline and a correctness regression.

## Initial debt inventory
- README processing diagram was stale after phase 8; corrected in 9.1.
- Production parser packaging and effective target-host containment remain open.
- Single coordinator, crash recovery and coordinated restore require validation.
- Existing phase 6 measurements are historical, not a current baseline.
- Inspect query pagination, streaming allocations and worker scheduling before
  proposing changes; no bottleneck is established yet.
- Keep JMH dependencies outside production artifacts.

## Exit criteria
Document raw and summarized results, environment and limitations. All existing
functional/security tests must remain green. Changes must preserve tenant
isolation, durability and bounded resources. Record unqualified capabilities
rather than claiming production readiness from a passing benchmark.

## Initial benchmark implementation

The opt-in riddler-benchmarks module measures RDP1 encoding/decoding,
response JSON and SHA-256 digest reuse. See [benchmark guide](benchmarks.md).
A forked CI smoke run checks the executable harness; measured baselines and
remaining architecture debt review are still open.

## 9.4 PostgreSQL baseline

The catalog baseline provisions fresh PostgreSQL 17 databases using actual
Flyway migrations, then inserts deterministic synthetic published receipts
with 50% live references and 50% cleaned historical generations at 10k and
100k total operations. SQL-only fixtures deliberately contain no physical
blobs and must never be opened by a runtime coordinator. Three successive
EXPLAIN ANALYZE BUFFERS SETTINGS runs record metadata lookup, first and deep
OFFSET list pages, active-content lookup and cleaned-generation pagination,
plus table/index size and host context. The first run is not guaranteed cold
because fixture insertion and VACUUM warm caches. Literal SQL is not identical
to JDBC prepared-plan behavior. This baseline does not measure transaction
contention or pool acquisition; those require a separate concurrent harness.
No index, query or production schema changes before measurements.

Catalog baseline #1 passed at 6034cb6. The follow-up emits unaligned JSON
plans and a validated 30-row CSV summary, with execution/planning time,
returned rows and shared buffer hits/reads, also printed to CI logs.
Raw plans remain the primary evidence; no optimization is justified until
actual measured plans and timings have been inspected.

## Measured pagination baseline and candidate

Run 50014531182 at 90b5c95 passed; median execution time in ms (three runs):

| Query | 10k operations | 100k operations |
|---|---:|---:|
| Metadata | 0.126 | 0.136 |
| First page | 0.288 | 0.571 |
| Deep OFFSET | 10.007 | 86.452 |
| Active lookup | 0.034 | 0.046 |
| Cleaned page | 0.027 | 0.037 |

Deep offsets were 4900 and 49900; root shared hits increased from 448 to
4975. No shared reads were reported. Sustained run 50013486701 also passed;
resource results remain to be analyzed. Full/parser #263 passed.
The next baseline compares two keyset predicates using the existing ordering
(created_at DESC, file_id ASC), including a redundant timestamp upper bound
that may enable a better index range. Cursor selection occurs outside timing;
exact ordered IDs must match the OFFSET page in the static fixture. The
42-plan report preserves all original queries. No API or schema change yet.
Equal-timestamp, concurrent mutation, cursor validation and public API contract
require separate qualification before adoption.

## Cursor qualification

Run 50015994442 at 445bcaf passed all 42 plans after a Maven Central retry.
Median execution times (ms) for 10k/100k operations respectively: OFFSET
8.694/78.794, cursor 0.926/0.954, bounded cursor 0.098/0.174. At 100k,
bounded cursor is approximately 453x faster for this deep-page SQL execution;
shared hits fall from 4975 to 267. No shared reads were reported. The cursor
was already known, and its acquisition cost is not included. These are not
HTTP timings or production SLA evidence. Next run adds one million operations
and groups 20 receipts per timestamp (10 live), with the deep offset positioned
inside a timestamp group to exercise the UUID tie-breaker. Exact ordered page
identity must still match OFFSET. New fixture distribution differs from the
previous unique-timestamp dataset, so compare variants within each run.
No runtime interface or public API change until the expanded qualification.

## Repository cursor capability

Run 50023414086 at 8c9af02 passed all 63 plans including timestamp ties.
Median deep OFFSET / bounded cursor execution in ms: 10k 9.008/0.094,
100k 79.465/0.166, 1M 808.616/0.247. At 1M the cursor plan reported 285
shared hits and zero shared reads, versus tens of thousands of shared reads
for OFFSET. Known cursor only; not end-to-end latency. Full/parser #265 passed.
Introduce FileCursor and optional SharedFilePageReader in core; PostgreSQL
implements the measured predicate using bound parameters and existing indexes.
Existing SharedContentRepository and OFFSET callers are unchanged. Tests cover
same timestamps, PostgreSQL UUID ordering, deleted cursor, tenant isolation,
limits and end-of-list. This is repository-level only; service/REST capability,
wire cursor encoding and public contract remain open. No schema migration.

Full/parser #266, REST local CAS #9, CAS-S3 #5, filesystem #10 and JMH
smoke #4 passed at eb6136a. The storage-facing FilePageReader capability
is now forwarded by the coordinator, managed runtime and service, preserving
ownership checks and the secured service READ permission. Non-capable storage
is explicitly unsupported; no OFFSET fallback. Public REST endpoint and
service-specific tests remain the next qualification step.

## Catalog contention experiment

Opt-in Testcontainers PostgreSQL 17 benchmark directly exercises the real
catalog with 1, 4, 10, 20 and 40 concurrent workers against the existing
10-connection pool. Each worker reserves and abandons 50 unique candidates;
no physical files, HTTP, or coordinator are involved. A start barrier and
bounded futures coordinate the workload. Record p50/p95/p99/max for pool
acquisition, advisory lock and whole mutation, plus mutation throughput.
All samples must be present, no failures or pending reservations, and the
expected cleanup journal must remain. These stages overlap and must not be
summed. Scenarios use distinct tenants in one database; catalog history
accumulates, pool startup is only partially warmed, and there is one trial
per concurrency level. This isolates contention rather than proving maximum
application capacity. No changes to lock scope or pool sizing.

Contention run #1 at f66e0cf completed the single-worker measurement but
failed the cleanup-journal assertion (51 instead of 50). The warm-up
abandon correctly created one additional cleanup record. Complete that
synthetic warm-up generation before clearing telemetry and beginning the
measured workload, and assert an empty pending journal. The measured
cleanup-count assertion is unchanged. Full/parser #275 and CAS #18,
CAS-S3 #14 and filesystem #19 passed. A complete contention run is pending;
partial single-worker results are not a scaling baseline.

## Measured catalog contention and repeat qualification

Run 50065081560 at 577f8e2 passed 7,500 mutations. Results (ms unless throughput):

| Workers | Mutations/s | Pool P99 | Lock P99 | Mutation P99 |
| --- | ---: | ---: | ---: | ---: |
| 1 | 782.979 | 0.019 | 1.036 | 2.601 |
| 4 | 1192.670 | 5.714 | 6.655 | 9.772 |
| 10 | 1133.788 | 31.217 | 13.363 | 38.882 |
| 20 | 1675.976 | 57.656 | 7.346 | 62.691 |
| 40 | 1798.697 | 272.047 | 7.236 | 277.087 |

Pool acquisition dominates high-concurrency tail latency in this trial;
percentiles are not additive. At 40 workers throughput increased 7.3% over
20, while mutation P99 increased 4.4x. Pool creation, accumulating history,
and short trials confound conclusions. Repeat with three seeded shuffled
orders, wait for ten database sessions before each trial, and retain all
45 stage summaries (22,500 measured mutations). Session count verifies pool
population, not that every connection has executed a warm-up transaction.
No pool tuning or lock changes yet. Full/parser #276, CAS #19, CAS-S3 #15,
filesystem #20 passed.

## Repeat contention qualification

Run 50074898421 at 9619004 passed all 22,500 measured mutations. Median of
three trial-level summaries (not pooled percentiles):

| Workers | Mutations/s | Pool P99 ms | Lock P99 ms | Mutation P99 ms |
| --- | ---: | ---: | ---: | ---: |
| 1 | 1531.609 | .001833 | .157330 | .968259 |
| 4 | 1809.104 | .002594 | 3.441401 | 4.410383 |
| 10 | 1601.931 | .003235 | 11.744832 | 12.921238 |
| 20 | 1730.891 | 101.152003 | 9.770667 | 107.297483 |
| 40 | 1787.433 | 401.946992 | 8.119517 | 407.307994 |

Four workers delivered comparable throughput to forty, with approximately
92x lower median trial P99. Next compare a fair experiment-only admission
limit of four to unrestricted concurrency, including admission queue time
in end-to-end operation latency. This avoids mistaking a relocated queue
for an improvement. Add 2/6/8 worker levels. The experiment is not a
production admission policy; no rejection, timeout or fairness SLA implied.

Admission comparison run #4 at 00b1a97 passed the unrestricted Maven test
(120 summaries), but the workflow wrote rows to summary.csv instead of the
cap-specific file and failed the header-inclusive row count. The cap=4 run
was not reached. Correct both append and validation paths; preserve the
121-line requirement for each strategy. Unrestricted median trial results:
4 workers 1837.833 mutations/s, end-to-end P99 4.275354 ms; 40 workers
1862.705 mutations/s, end-to-end P99 398.493868 ms. No comparison claim
until both strategies pass. Full/parser #278 and CAS #21, CAS-S3 #17,
filesystem #22 passed.

## Admission experiment results and architecture decision

Run 50077277541 at c3940da passed both strategies (240 stage summaries,
54,600 measured mutations). Median of three trial-level end-to-end P99
values, including admission queue, and throughput:

| Workers | Unrestricted P99 ms | Cap 4 P99 ms | Unrestricted mutations/s | Cap 4 mutations/s |
| ---: | ---: | ---: | ---: | ---: |
| 1 | .713 | .900 | 2157.480 | 2397.862 |
| 2 | 1.604 | 1.819 | 2681.439 | 2650.941 |
| 4 | 3.655 | 3.432 | 2607.381 | 2615.934 |
| 6 | 5.460 | 4.943 | 2607.025 | 2544.571 |
| 8 | 7.500 | 5.834 | 2564.846 | 2704.082 |
| 10 | 9.666 | 6.802 | 2606.023 | 2709.251 |
| 20 | 31.235 | 11.854 | 2650.183 | 2795.877 |
| 40 | 75.453 | 21.743 | 2710.756 | 2816.508 |

At 40 workers, cap 4 reduced end-to-end P99 by 71.2%; throughput was 3.9%
higher in this run. Pool P99 fell from 71.814 to .006862 ms, lock P99
from 5.583 to 1.773 ms, and admission P99 was 19.476 ms. These percentiles
are not additive. Both arms are short closed-loop catalog experiments;
cap 40 ran first, each arm uses a fresh test database, and JVM/host noise
and ordering remain potential confounders. No inference of a production
throughput increase, queue fairness SLA or HTTP capacity is warranted.
Full/parser #279 passed.

Decision: retain the existing advisory transaction lock and pool size 10.
Investigate a mutation-only admission port with fair, finite queue,
interruptible bounded wait, explicit overload outcome, no permit leaks,
and separate queue telemetry. Never acquire a permit while holding a JDBC
connection; never hold one across physical blob I/O. Reads and processing
job operations require separate analysis, and admission failure after an
external side effect must preserve durable recovery and idempotency.
An experimental primitive may be tested in isolation, but wiring into the
repository is deferred until lifecycle, cleanup/recovery and HTTP overload
mapping are reviewed. Keep production behavior unchanged by default.

## Admission integration safety review

Full/parser #280 and filesystem #23, CAS #22, CAS-S3 #18 passed at
296e1d7; all four MutationAdmissionTest cases passed.

Review of DeduplicationCoordinator, UploadPublication and CleanupProcessor:

| Operation | Admission consequence |
| --- | --- |
| reserve | Before physical candidate write; rejection can be safe only with known no-side-effect outcome |
| publishNew / attachVerified | Candidate already exists; compensation must remain available |
| abandon | Compensation and exclusive-start recovery; must not be blocked by user admission |
| detach | User-visible mutation; distinguish rejection before transaction from unknown commit outcome |
| completeCleanup | Physical generation may already be deleted; preserve durable journal and retry |
| read / active / list | Separate workload; do not apply mutation admission indiscriminately |

Publication and retirement already serialize on the coordinator monitor;
the repository benchmark bypasses that monitor. Repository-level admission
results therefore cannot establish a server-level improvement. Waiting for
admission while holding the monitor could delay unrelated metadata reads,
cleanup and shutdown. Uploads already have count and byte admission limits.
A second queue may increase complexity without increasing useful capacity.

Decision: keep MutationAdmission in test scope. Do not introduce repository
rejection or HTTP 429 mapping for partially completed mutations. Reconsider
only after a mixed server workload demonstrates a bottleneck in the real
call path, with recovery and shutdown regression tests. Existing lock and
pool configuration remain unchanged. Mark isolated database performance
qualification complete, with production admission a deferred optimization.

## 9.5 Current storage baseline

Requalify the phase 6 paired upload harness at the current revision, rather
than using historical results as current capacity. The dedicated workflow
runs 32 scenarios: local CAS and SeaweedFS 4.57 CAS-S3, 1/10 MiB payloads,
4/8 workers, 0/100% duplicate selection, two trials with reversed profile
order, 100 measured uploads each. Fixed 512 MiB test JVM maximum heap,
seed 42, fresh PostgreSQL 17 and storage per scenario. Existing warm-up,
raw upload samples, JVM process deltas, and paired Prometheus snapshots
are retained; stage summary includes the new database pool acquisition
metric. Validate 32 raw CSVs before summarizing. The workload bypasses HTTP,
uses same-host S3, and does not measure cold reads or target network latency.
The two repetitions are exploratory, not statistical proof of regression.
No production tuning. Next isolate streaming allocations and mixed read/write
behavior before deciding whether a storage optimization is warranted.

### Comparison buffer experiment

Review: ContentVerifier compares candidate and pinned winner byte-for-byte
using two 8 KiB buffers, bounded by descriptor size. S3BlobStore first
stages and hashes uploads on disk, then conditionally publishes via the SDK;
remote comparison consequently reads two remote streams. Preserve this
integrity and durability behavior. An opt-in in-memory loop experiment
compares 8/32/64/256 KiB buffers, three seeded shuffled trials, 100 measured
10 MiB comparisons per size/trial, with per-thread allocation and latency.
Mismatch and unequal-length checks remain. This is a copied comparison
kernel, not a production-path benchmark, JMH substitute or remote I/O
measurement; JIT/GC and shared source array cache effects may influence it.
Use it only to screen candidates before measuring actual storage streams.
No runtime buffer changes.

Buffer baseline #1 (50112383331) passed at 671b56d. Median of three trial
summaries, 10 MiB equal payloads (P50/P99 ms, allocated bytes per operation):
8 KiB .529/.595/16416; 32 KiB .804/.862/65568; 64 KiB .817/.880/131104;
256 KiB .901/1.030/524320. No larger buffer improved this memory kernel.
The original experiment used the same source array for both streams despite
its comment; destination comparison buffers were separate. Follow-up fixes
source independence and adds two actual filesystem streams (warm page cache,
including open/close), retaining all four buffer sizes and three trials.
This still mirrors rather than invokes the production verifier, and does
not isolate physical disk reads or represent S3. Keep 8 KiB unchanged
until additional evidence warrants tuning.

Expanded memory/filesystem baseline #2 (50112749888) passed at 310cd26.
Median of three trial P50/P99 in ms, memory and filesystem respectively:
8 KiB .855/.960 and 2.078/2.248; 32 KiB .952/1.005 and 1.843/1.904;
64 KiB .954/1.086 and 1.746/1.798; 256 KiB 1.030/1.195 and 1.701/1.820.
Filesystem allocation per comparison: 17216/66368/131904/525120 bytes.
64 KiB reduces warm filesystem P50 about 16%, but increases memory cost;
retain 8 KiB until actual storage workload evidence supports tuning.

Next run the same comparison kernel against real S3BlobStore streams from
separate immutable 10 MiB objects in a disposable SeaweedFS 4.57 container.
Three shuffled trials, four buffer sizes, 30 measured comparisons each,
360 total comparisons (720 GET streams); five warm-ups per size/trial.
Measure open/read/close latency and caller-thread allocation, not total SDK
or container memory. Validate equal bytes and descriptor length on every
comparison. With 30 samples nearest-rank P99 equals max, not a robust tail
estimate. This is same-host warm-content I/O, not production network or
end-to-end upload latency. No runtime buffer changes.

Storage baseline and S3 comparison kernel passed; see [current storage results](phase-9-storage-results.md). Retain production buffer size pending measured whole-path effect. Requalify the existing local CAS mixed-workload harness on the current revision, 4/8/16 workers, 0/20/50% writes, 1000 operations each, 512 MiB heap. This is a hot-content workload without HTTP or remote storage. Avoid introducing caching or admission changes on upload-only evidence.

Local mixed storage baseline passed, see phase-9-storage-results.md.
Retain current concurrency defaults. Next qualify a buffer candidate through
actual upload publication, rather than tuning the mirrored kernel alone.

## Whole-path buffer A/B experiment

Use the existing real upload benchmark on both CAS profiles, 10 MiB,
4 workers, 100% duplicate selection, 100 measured uploads per scenario.
Two trials reverse profile and buffer order; compare 8 KiB and 64 KiB
(8 scenarios, 800 uploads). CI changes only the two allocation sizes in
the checked-out ContentVerifier source, verifies the exact source anchor,
and clean-builds each variant. No experimental runtime configuration or
production code changes committed. Retain raw latency samples, JVM process
deltas and stage metrics; heap cap 512 MiB. This isolates a candidate change
through actual publication but remains same-host and short-run; no automatic
adoption. Full CI still required before merge.

## 9.6 Parser process baseline

Extend the existing packaged parser smoke harness with opt-in repeated
synthetic extraction timing: text, PDF, DOCX, XLSX and PPTX, three shuffled
format orders and ten fresh process invocations per format/trial/profile.
150 measured exchanges each for standalone JVM and restricted Docker,
300 total. Validate MIME and extracted text on every exchange; retain
existing malformed-file smoke checks. Raw elapsed times include subprocess
launch, protocol exchange, extraction, exit and container removal, not
isolated JVM startup. Images are prebuilt. Standalone and container CPU/GC
settings differ, so this is a profile comparison rather than pure container
overhead. Ten samples per trial make P95 the maximum. No untrusted inputs
in the standalone benchmark; production activation remains prohibited.

Whole-path buffer A/B passed all 800 uploads. Keep the existing 8 KiB
buffer, see phase-9-storage-results.md. Close exploratory 9.5; target-host
qualification remains open. Continue 9.6 parser process measurements.

Parser baseline run 50116582506 at 99711fc passed all 300 exchanges.
Median trial P50 ms standalone / restricted Docker: TXT 248.574/566.710,
PDF 458.032/1032.575, DOCX 533.212/1188.447, XLSX 587.357/1258.998,
PPTX 645.566/1421.563. A Log4j missing-provider warning appeared during
build; extraction validation passed. Do not equate profile difference with
pure container startup cost. Preserve isolation.

Next benchmark two shuffled trials of 1/2/4/8 concurrent Docker invocations,
40 balanced synthetic documents per level (320 total). Measure batch
throughput and service time including removal; service time excludes
executor queue wait, while batch wall time includes it. Verify every output
and no leftover named containers. This is a test harness, not production
worker scheduling or overload qualification; memory sampling remains open.

## Concurrent parser results and scheduler review

Run 50117824406 passed 320 extractions and residual-container check.
Mean of two trial summaries (not pooled percentiles):

| Slots | Documents/s | P50 ms | P95 ms |
| ---: | ---: | ---: | ---: |
| 1 | .8795 | 1220.970 | 1493.626 |
| 2 | 1.5795 | 1311.682 | 1630.136 |
| 4 | 2.4115 | 1688.891 | 2072.403 |
| 8 | 2.3425 | 3424.374 | 4405.720 |

Service time excludes executor queue wait; batch rate includes it. Four
slots are an exploratory tuning candidate only. Production scheduler uses
fixed-delay polling, one durable claim per slot and no prefetch. Default
one slot per plugin, aggregate maximum 32; poll 1s, lease 5min, retry 10s,
drain 30s. Actual throughput includes polling, DB, content acquisition and
result persistence, absent from this harness. Preserve defaults. Shutdown
retains ownership when active workers cannot drain. Review timeout/lease
relationship and durable backlog in real composition before activation.
Full/parser #291 passed. Memory qualification remains open.

## Parser resource probe

Measure cgroup v2 memory.peak from inside each restricted Docker container
immediately after the Java child exits and before container removal. The
measurement-only shell wrapper preserves the existing Java flags, memory,
CPU, PID, user, network and filesystem restrictions. It adds shell overhead
and does not change the production launcher. Four concurrency levels,
1/2/4/8, twenty balanced synthetic documents each, eighty samples total.
Validate the protocol response and cgroup peak for every extraction, then
verify no remaining parser containers. This is per-container charged memory
(including cache/native memory), not JVM heap, process RSS or simultaneous
aggregate host peak. Requires readable cgroup v2 memory.peak; fail closed
if unavailable. Target-host/rootless and large-input qualification remain open.

## Measured parser resource baseline

Run 50119714623 at 07e4554 passed all 80 synthetic extractions and the
container policy probe. Maximum reported per-container cgroup peaks for
1/2/4/8 slots were 67346432/66510848/67358720/66478080 bytes
(approximately 64 MiB each), under the 256 MiB container limit.
Full Maven CI, parser performance and concurrency workflows also passed.
These maxima are not simultaneous aggregate memory measurements and do not
establish safe capacity for large or adversarial inputs. Preserve current
worker defaults and container budgets. Before production activation qualify
representative large inputs, aggregate host memory, rootless target-host
behavior and scheduler lease/drain behavior. Packaging emitted missing
logging-provider and overlapping shaded-resource warnings; track these for
deployment review.

## 9.7 Resilience qualification scope

Next establish a disposable local CAS backup/restore drill using the actual
PostgreSQL schema and immutable blob root. Stop the coordinator before taking
both backups, restore into an isolated database and root, preserve namespace
binding, and verify metadata, byte-for-byte downloads, duplicate logical
references, deletion isolation and restart recovery. Use synthetic fixtures
and explicitly record backup/restore duration and integrity results. Do not
claim online backup consistency or remote CAS recovery from this local drill.

### Local CAS restore and abrupt restart

Run 50125152039 at f8dddc2 passed the offline restore drill and full Maven
CI passed at the same revision. Three logical references to two physical
blobs restored successfully; two surviving references verified after deletion
and graceful restart. Backup took 0.166 s, restore 0.230 s for the small
synthetic dataset (not production capacity evidence). PostgreSQL 17 dump and
restore tools run inside the service container with archive streaming to/from
the runner. The next test kills the restored JVM with SIGKILL after completed
operations and verifies acknowledged state, deletion visibility, catalog/blob
integrity and readiness time on restart. This is not an in-flight publication
fault injection or power-loss simulation. CI for the new test is pending.


### 9.7 Resilience evidence and review

Run 50126989901 verified SIGKILL after acknowledged mutations (local CAS).
Full Maven runs 50132747464 and 50154961102 passed the deterministic child
JVM halt suite for both local CAS and SeaweedFS 4.57 CAS-S3: after reserve,
before/after publishNew, before/after attachVerified, and after physical
deletion before completeCleanup. Tests exercise real PostgreSQL and blob
adapters through the coordinator; repository proxies inject faults only
in tests. They check durable journal state, logical references, survivor
bytes and physical blob counts; remote cases also match object keys to
catalog references. This is process failure, not disk power loss or a
network partition. Existing remote reconciliation tests cover delayed
publication after cleanup acknowledgement.

Run 50160867130 passed both offline restore profiles (remote job rerun
after Maven Central HTTP 429 prevented its first build). Full Maven and
parser run 50160867236 passed at c450b86.

| Profile | Backup s | Restore s | Crash-to-ready s |
| --- | ---: | ---: | ---: |
| CAS | 0.116 | 0.230 | 1.089 |
| CAS-S3 | 0.664 | 1.789 | 1.578 |

Three references to two unique payloads restored; two surviving references
verified after deletion, graceful restart and SIGKILL. Remote restore uses
a separate bucket, database and root; production startup checks namespace
binding. The fixture is approximately 2 MiB of unique live payload data.
These timings are single small CI drills, not RTO/RPO commitments.

Review of the new tests and restore harness: no production changes or
dependencies; preserve exclusive single-host ownership, journal-based
compensation and immutable generation identity. The offline copy assumes
all writers are stopped; it is not an atomic cross-resource snapshot.
The remote drill verifies referenced bytes but does not assert the absence
of every unreferenced object in the backup; remote crash tests assert exact
object sets after recovery. Backup archive authentication, independent
failure domains, online backups, external writers, network partitions,
power loss, large datasets and target-host disaster recovery remain
unqualified. Do not copy a live root or run the CI script against production.
No HA or production activation claim.

Close the exploratory 9.7 CI scope; carry these operational limitations into
9.8 deployment validation and 9.9 activation gates.


## 9.8 Deployment and observability

Initial deployment inventory: the server Dockerfile uses a Maven build stage
and Temurin 21 JRE runtime, with exec-form Java entrypoint but no explicit
non-root user or writable data mount. The Compose full profile deliberately
publishes no HTTP because the server binds container loopback. Preserve that
security boundary; do not broaden binding or publish unsecured HTTP to make
a smoke test pass.

First gate: qualify the packaged Linux image using a disposable filesystem
development profile, container-local HTTP checks, explicit writable storage,
non-root UID, read-only root filesystem, bounded temporary filesystem,
dropped capabilities and no-new-privileges. Verify upload/download,
restart persistence, SIGTERM exit, and absence of external port publication.
Keep the first gate separate from CAS/JWT, reverse proxy and parser
activation. Record image/runtime configuration and limitations.

Subsequent gates: qualify CAS deployment and ownership, audit health and
metrics semantics (secure diagnostics remain private), inspect logging
and shaded packaging warnings, verify bounded shutdown and document
operational commands and target-host acceptance criteria. No production
activation or target RHEL certification from Ubuntu CI alone.
