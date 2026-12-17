# Phase 8 — Content processing extensions

Baseline: master c19dacb; post-merge CI #130 passed.
Java 21, Maven, no Spring. Experimental single-owner CAS scope.

| Gate | Deliverable | Exit evidence |
|---|---|---|
| 8.1 | ADR and processing domain contracts | Immutable job identity, lifecycle and result semantics; contract tests |
| 8.2 | Trusted startup SPI and registry | Explicit enablement, duplicate/unknown ID rejection, architecture tests |
| 8.3 | Durable PostgreSQL job orchestration | Atomic publication/deletion, lease fencing, crash/retry integration |
| 8.4 | Tika extraction adapter | Dependency review, bounded output/input, parser isolation design |
| 8.5 | ClamAV scan adapter | Protocol qualification, complete stream, fail-closed verdicts |
| 8.6 | Tenant-scoped processing status and metadata | Authorized API, bounded results, deletion visibility |
| 8.7 | Operational recovery and resource budgets | Worker shutdown/drain, timeout, retry, backpressure and metrics |
| 8.8 | Regression, security review and merge | Full CI, dependency scan, known limitations, explicit merge approval |

## Initial scope

Processing is disabled by default; only CAS/CAS-S3 may enable it after
transactional job support is wired. Both use the same PostgreSQL catalog.
One configured tenant per server, no runtime plugin installation, no
cross-tenant caching, no external job broker, no automatic backfill.
Original file bytes are immutable. Processing failures cannot corrupt storage.
Advisory scanning is not a quarantine gate. Production parser isolation,
malware gating, distributed workers and operational qualification are
separate explicit gates. See ADR 0007.

## Architecture

```mermaid
flowchart TD
    HTTP[Secured HTTP] --> S[File service]
    S --> CAS[CAS coordinator]
    CAS --> PG[(PostgreSQL catalog and processing jobs)]
    CAS --> B[Blob store port]
    W[Processing worker] --> J[Job repository port]
    J --> PG
    W --> R[Leased content reader port]
    R --> CAS
    W --> P[Processor SPI]
    P --> T[Tika adapter]
    P --> C[ClamAV adapter]
```

Arrows show intended runtime collaboration, not Maven dependency direction.
No processing plugin may depend on storage implementation or HTTP classes.
No storage transaction spans parser/scanner calls.

## Status

8.1 domain contracts implemented: ProcessingJobId, ProcessingStatus, ProcessingClaim,
ProcessingJob, ProcessingResult and ContentProcessor in riddler-core. Immutable
snapshots validate identity, scheduling and claim invariants. Result attribute
limits are UTF-16 character counts, not serialized byte budgets; persistence
and API adapters must enforce their own encoded limits. Verdict remains distinct
from lifecycle. The interface is a trusted internal contract, not a sandbox;
full stream validation and result/claim fencing are later orchestration gates.
Unit tests added; CI pending. No new runtime dependency or behavior yet.

## 8.2 Processor SPI

ProcessorProvider, ProcessorConfiguration and ProcessorRegistry reside in
riddler-spi under the dedicated processing package. Discovery uses
ServiceLoader at startup; trusted factories must not allocate resources
until open. Discovered does not mean enabled. Unknown enabled IDs and duplicate
IDs reject registry construction. Opening requires explicit enablement and
exact configuration revision, so old jobs cannot silently execute under a
changed policy. Each open creates a caller-owned instance; concurrency and
shutdown belong to orchestration. Configuration is immutable and redacted
in diagnostic strings. Actual production adapter registration, server wiring
and architecture enforcement remain pending. A test-only service descriptor
exercises discovery, enablement, ownership and revision rejection. CI pending.

## 8.3 Durable job schema and worker port

CI #133 verified the core contracts. V9 adds a tenant/logical-file scoped
processing table with composite identity, scheduling, attempt fencing,
result-state checks and partial due/lease indexes. The live CAS reference
foreign key cascades removal on deletion: cancellation is represented by
absence of the job and result, not a retained CANCELLED tombstone. Permanent
CAS publication receipts prevent reuse of published logical IDs. This is a
privacy-oriented refinement of ADR 0007; durable cancellation history is
not retained. Late completion must be a conditional update, never an upsert.
The worker-facing ProcessingJobRepository separates claim/complete/fail/read
from transaction-local publication and deletion. Database clock is authoritative.
Result JSON storage is capped at 128 KiB encoded; core limits still apply.
V9 is schema only: no automatic job creation, worker implementation, or
runtime enablement yet. Migration/schema tests and CI pending.

## PostgreSQL worker repository

PostgresProcessingJobRepository borrows a DataSource and uses bounded transactions,
SKIP LOCKED claim selection, fresh database-generated attempt IDs, database-time
leases and bounded exhaustion cleanup. Completion/failure are conditional updates
on tenant, file, processor revision, attempt ID, attempt number and live lease.
Results use parameterized PostgreSQL JSON object construction, no new serializer.
Reads are tenant-scoped and bounded. CI #134 verified the SPI. Repository integration
tests, transactional enqueue, and worker runtime remain pending; no activation yet.

## Repository integration and product documentation

CI #136 passed compilation and existing regression, including V9 migrations.
PostgresProcessingJobRepositoryTest adds actual PostgreSQL coverage for concurrent
claiming, tenant/revision isolation, retry, lease expiry, stale attempts, JSON
round-trip and deletion. It seeds a job explicitly as a fixture; transactional
production enqueue remains pending. CI for the new integration test pending.
README now describes the usable product, startup, storage, secured API and
operational limitations, without development phase history or CI chronology.

## Transactional publication

CI #137 passed repository integration and regression. Both CAS publication paths
share the same private publish transaction. The PostgreSQL catalog now accepts an
immutable trusted processor/revision policy (maximum 32 processors); existing
constructors use an empty policy. Publication inserts one job per configured
processor after inserting the live reference, before commit. No enqueue on retry,
reservation, receipt lookup or startup. Deletion already cascades jobs. Integration
test covers new/duplicate content, retry, forced enqueue rollback, deletion and
disabled/restarted catalog. CI pending. Provider composition and worker runtime
remain unwired; no runtime configuration change or processing execution yet.

## Worker execution unit

CI #138 verified transactional publication. ProcessingWorker in service claims
one job at a time through the repository, using injected tenant-bound reader and
processor factory ports. It closes the processor and leased content handle before
completion; validates identity, expected size and full consumption for CLEAN;
and rejects observed stream failures. It does not infer a verdict itself.
Execution failures request a fenced retry; ambiguous persistence failures propagate.
One synchronized slot per worker instance, no prefetch. Scheduler, actual CAS
reader binding, registry composition, enforced execution deadline and shutdown
remain pending. A lease is not a thread or parser timeout. Tests added; CI pending.

## Scheduler and drain contract

CI #139 stopped before compilation: Maven Central HTTP 429 resolving
maven-clean-plugin 3.2.0. Worker verification remains pending.
ProcessingScheduler schedules one fixed-delay task per distinct worker, maximum
32 slots, no prefetched jobs or unbounded task submissions. Polling failures
are logged without exception contents. Shutdown cancels future polls and drains
active slots; timeout/interruption reports failure, and ownership must remain
held until a subsequent successful close. No forced thread termination or hard
execution timeout. Composition integration is still pending. Unit tests cover
bounded execution, drain timeout, retryable close and transient polling failure.

## CAS runtime composition

Local and remote CAS now accept explicit PROCESSING_PLUGINS=id:revision selections.
Empty selection leaves processing disabled; discovery rejects unknown providers.
Per-plugin settings use PROCESSING_PLUGIN_<id>_ prefix, with prefix removed.
Maximum 32 slots total, one per plugin by default; PROCESSING_MAX_BYTES defaults
to the upload limit. Fixed initial 1s poll, 5min lease, 10s retry, three attempts,
30s shutdown drain. The PostgreSQL catalog owns the worker repository connection
pool. The reader checks tenant and uses the existing CAS download lease. Offline
migration and initialization do not enqueue or schedule jobs. Server rejects
processing selection on legacy providers. Shutdown drains processing before
closing coordinator resources. No real processor providers packaged yet; CI and
composition integration tests pending. Plugin configuration revision is a trusted
operator-managed identifier, not an automatic configuration digest.

## Local runtime verification

CI #140 and #141 passed worker, scheduler and composition regression tests.
CasProcessingRuntimeTest adds test-only ServiceLoader discovery, disabled and
unknown selection checks, actual PostgreSQL/local CAS publication, two worker
slots, duplicate-content logical jobs, persisted results, no implicit backfill,
tenant isolation, shutdown/reopen and deletion. The test processor counts bytes
and returns NOT_APPLICABLE, never a scan verdict. New test awaits CI; remote
CAS-S3 enabled-processing and packaged production adapters remain unverified.

## Remote runtime verification

CI #142 passed the local CAS processing integration regression. The new
CasS3ProcessingRuntimeTest exercises the equivalent lifecycle against PostgreSQL
17 and SeaweedFS 4.57, including disabled processing, plugin discovery, duplicate
content, persisted results, restart, tenant isolation and deletion while retaining
read access to the surviving logical file. No production code or dependency
changes. Remote test CI remains pending; this does not qualify production
remote processing or complete operational recovery gates.

## Runtime shutdown review

CI #145 passed after the remote integration coverage and managed-storage shutdown
fix. Normal close now drains the processing scheduler before closing shared CAS
resources, matching startup failure cleanup. A local integration regression
captures the two newly created processing threads and checks that both terminate
after storage close; this assumes the default non-parallel test execution.
Regression CI pending. Hard processor deadlines, parser isolation, operational
metrics and full recovery qualification remain open gates (8.4–8.8).

## 8.4 Tika dependency and isolation baseline

CI #148 passed the shutdown regression; orchestration gate 8.3 is closed for
experimental single-owner scope. Introduce riddler-processing-tika as a separate
reactor module depending on SPI and tika-core 4.3.0 only. Apache License 2.0;
release and security review baseline: https://tika.apache.org/download and
https://tika.apache.org/security.html (2026-12-16). 4.3.0 contains the fix for
CVE-2026-149058 affecting earlier OCR-enabled releases. No OCR, parser bundle,
server packaging or service registration is introduced by this build step.
Dependency tree and vulnerability scanning still require CI verification,
including inherited BOM compatibility. Initial adapter will restrict input and
output; actual hostile document parsing requires supervised process isolation
with OS resource and network limits. No production enablement yet.

## Bounded MIME observation

CI #151 passed the initial Tika module build. TikaContentProcessor now uses
MimeTypes directly on a byte-array sample of at most 64 KiB, without filename
or declared MIME hints. It rejects a truncated sample, does not close the
caller stream, and reports detectedMimeType, sampleBytes and sampleLimited
with NOT_APPLICABLE verdict. Prefix detection is advisory, not complete file
validation; it may miss container-specific types. Unit tests cover PDF magic,
read budget, ownership and truncation. CI pending. No provider registration,
server packaging, document parsing or production isolation is introduced yet.

## Tika SPI registration

CI #154 passed bounded MIME detection and unit tests. TikaProcessorProvider
registers the trusted `tika` factory through ServiceLoader in the isolated
module. Discovery does not enable execution. The initial fixed-budget processor
accepts no plugin-specific settings; unexpected keys are rejected at processor
open without echoing values. The existing registry enforces exact configuration
revision and explicit enablement, and each open returns a separate instance.
Tests cover these contracts. Configuration rejection occurs at open, not at
registry construction; startup validation remains a follow-up. No server
packaging or untrusted document extraction is enabled. CI pending.

## Startup configuration validation

CI #158 passed Tika SPI discovery and configuration tests. ProcessorProvider
now exposes a backwards-compatible, resource-free validateConfiguration hook.
ProcessorRegistry invokes it for enabled providers during construction before
storage startup; disabled providers are not validated or opened. Tika rejects
all unsupported settings at this point and also validates direct factory opens.
The default hook checks non-null configuration only; providers with additional
settings must explicitly implement validation. Regression tests cover enabled-only
validation, no allocation and redacted Tika rejection. CI pending. This change
does not validate external service availability or enable document parsing.

## Isolated protocol and experimental process supervisor

CI #170 passed RDP1 framing and strict Jackson response validation. The new
riddler-processing-process reactor module is independent of Tika, SPI, core
and storage. Its single-slot supervisor accepts already bounded byte arrays,
uses concurrent virtual-thread pipe tasks, discards stderr, clears inherited
environment variables, checks exit status and bounds output and execution.
Cleanup forcibly terminates the direct child and checks executor termination;
failed cleanup disables the instance. The synchronous OS launch cannot itself
be forcibly timed out, descendant containment is not provided, and cleanup
has a separate five-second budget. The byte-array interface deliberately avoids
asynchronous ownership of potentially uninterruptible CAS streams; aggregate
memory budgets and bounded staging must be reviewed before integration.
Child-JVM tests cover echo, reuse, output overflow, nonzero exit, timeout and
input limits. CI pending. No runtime wiring, Tika child, or OS sandbox yet.

## Experimental isolated extraction integration

Interim PR #7 merged the content processing foundation; post-merge CI #177
and workflow #8 passed. On phase-8-isolated-extraction, supervisor lifecycle
hardening rejects contention, preserves primary failures and initializes the
executor before launch. Child JVM regression tests cover interruption, blocked
stdin and stderr flooding. IsolatedTikaProcessor composes RDP1, the supervisor
and strict response mapping; it stages input synchronously outside the process
deadline. ParserChildMain currently detects MIME using Tika and extracts only
strict UTF-8 plain text, bounded to 4096 UTF-16 units. Unsupported formats fail.
IsolatedTikaProcessTest exercises the actual child JVM with a 128 MiB heap,
truncation, unsupported input and recovery. Test classpath is not a production
parser distribution. No server activation, OS sandbox or PDF/Office extraction.
CI #185 encountered Docker registry HTTP 401 pulling testcontainers/ryuk;
rerun requested. New end-to-end test awaits CI. Aggregate memory and cancellation
qualification remain required before activation.

### Parser module boundaries

RDP1 framing and validated response types live in riddler-parser-protocol.
The child entry point and extraction tests live in riddler-parser-runtime.
The runtime depends on the adapter only in test scope. Build with
`mvn -pl riddler-parser-runtime -am package` to produce the experimental
`riddler-parser-runtime/target/riddler-parser-runtime-3.0.0-SNAPSHOT-standalone.jar`.
The executable consumes binary RDP1 on stdin and returns binary RDP1 on stdout.
No server registration or OS sandbox is provided. Packaged JAR smoke testing
and CI verification are still required.

The independent `parser` CI job builds the parser reactor and exercises the
standalone JAR through RDP1 with `scripts/smoke-test-parser.py`. The full build
and its Docker-dependent integration tests remain unchanged and required for
merge. Parser smoke verification is not a substitute for OS containment.

### Resource and protocol review

CI #190 parser job passed including packaged JAR smoke testing. Full build
remains blocked by Docker image authentication. Exact-size request encoding
and decoding eliminate full-document buffer copies. The adapter now reserves
one per-instance slot before staging input; aggregate budgets across instances
and staging cancellation remain unresolved. Response serialization belongs to
the protocol module. These changes do not constitute OS isolation.

Format-specific extraction is now behind the internal DocumentExtractor contract.
PlainTextExtractor preserves strict UTF-8 validation and bounded output; the child
entry point owns framing, MIME detection and extractor selection. A contention
regression test checks rejection before input reads and slot reuse. The resource
budget is still per adapter, not global. CI verification pending.

ParserCapacity provides shared nonblocking admission before input staging.
Public default adapters share one slot; explicitly configured worker pools must
share the same capacity instance (1–32 slots). Each slot is a worst-case
admission unit, not a measured memory reservation. Separate explicit budgets,
failed process cleanup, native memory and input cancellation remain outside this
guarantee. Text and MIME bounds are centralized in ParserResponse. Tests cover
cross-adapter contention, failure release, exact text limit and Unicode boundaries.

### Experimental PDF text layer extraction

Parser CI #193 passed. PdfExtractor uses PDFBox 3.0.8 only in parser-runtime.
Tika MIME detection selects it for application/pdf. It rejects encrypted PDFs,
limits page count to 1000 and retains at most the protocol text limit via a
bounded Writer. No OCR, rendering, embedded extraction or active actions.
PDFBox may repair malformed PDFs; this is not strict structural validation.
Internal parser allocations remain subject to JVM/process limits, not the Writer.
Unit and routing tests added; packaged valid-PDF smoke coverage and OS containment
remain outstanding. Server activation remains disabled.

Parser CI #194 passed the initial PDF extractor tests. Additional real-child
integration tests cover PDF text, truncation, encrypted rejection and recovery.
The packaged JAR smoke script now generates a valid minimal PDF with xref offsets
and verifies extracted text through RDP1. No external fixture dependencies.
New tests await CI; OS containment and production resource qualification remain open.

### Experimental DOCX extraction

Parser CI #195 passed PDF integration and packaged smoke tests. Apache POI
6.0.1 is introduced only in parser-runtime. DocxExtractor handles main-body
paragraphs, rejects macro-enabled documents, configures POI entry size/count
and inflate ratio limits, and bounds retained text. ZIP/OOXML detection falls
back to Word package parsing; other packages must fail. Tables, headers,
footers, embedded objects and external retrieval are not implemented. ZIP
aggregate expansion, library internals, malformed packages, external links,
packaged smoke coverage and OS containment still require qualification.

CI #196 exposed an unsupported XWPFDocument.isMacroEnabled API call.
OoxmlPackageGuard now configures POI limits and checks package content types
and VBA part names before constructing the Word document model. Word main
part is required; a non-Word workbook rejection test was added. This is a
conservative package check, not exhaustive OOXML security validation.

Parser CI #197 passed the DOCX package guard fix. OoxmlFormatDetector now
classifies DOCX, XLSX and PPTX by recognized main-part content types, rejects
ambiguous packages and ordinary ZIPs, and routes through the extractor registry.
XLSX/PPTX extraction is not yet implemented. Package detection currently opens
the package separately from extraction; optimizing this and qualifying package
relationships and aggregate expansion remain follow-up work. CI pending.

### Experimental XLSX extraction

Parser CI #198 passed OOXML routing. XlsxExtractor reads stored string,
numeric and Boolean values, including cached formula results without formula
evaluation. It accepts at most 100 sheets, visits at most 10000 cells and
retains at most the protocol text limit. Tests cover routing, cached values,
truncation and rejection of other packages. POI builds a workbook model before
iteration; these bounds do not cap its internal allocation. No external link
resolution or formula evaluation is requested. Packaged smoke testing, OS
containment and resource qualification remain outstanding. CI pending.

### Experimental PPTX extraction

Parser CI #199 passed XLSX extraction; full build remains red. PptxExtractor
uses the existing POI dependency and OOXML guard to extract top-level slide
text shapes. Limits: 500 slides, 10000 visited shapes and the protocol text
limit. No rendering, embedded objects, notes, tables or grouped-shape traversal.
These traversal limits do not bound POI model allocations. Routing, truncation
and wrong-format rejection tests added; CI pending. All five planned formats
now have experimental implementations, not production activation. Office
packaged smoke coverage, aggregate ZIP budgets, package relationship review,
OS containment and resource qualification remain open.

Parser CI #200 passed all five format implementations. Shared BoundedText
centralizes retained-prefix limits, explicit truncation and surrogate handling
across all extractors, preserving strict UTF-8 validation for plain text.
Regression tests cover exact limits, overflow, split surrogates and traversal
limits. Aggregate ZIP expansion, double package opening, external relationship
policy, Office packaged smoke tests and OS isolation remain open. CI pending.

Parser CI #201 passed shared text bounds. OOXML routing now uses a scoped
package operation and the Office-specific OoxmlDocumentExtractor contract.
Detection and extraction share one opened package. The outer scope closes
packages on failure, including when model construction fails; POI model
closure can also close the package. Standalone extractor calls use the same
validated package path. CI and performance measurements remain pending.

Parser CI #203 passed OOXML lifecycle refactoring. ZipExpansionGuard streams
local ZIP entries before OPCPackage.open, counting actual inflated bytes with
limits of 1000 entries, 16 MiB per entry and 64 MiB total. POI's own inflate
ratio and entry limits remain enabled. This adds a decompression pass and does
not establish strict local/central-directory equivalence or bound all library
allocations. OS isolation and adversarial ZIP qualification remain necessary.
Tests cover exact limits, aggregate overflow, entry count and invalid input.
CI pending.

Parser CI #204 passed ZIP expansion tests. OoxmlRelationshipPolicy rejects
external package and part relationships, known active relationship types and
common embedded-object/ActiveX part names and content types before model
construction. The experimental policy rejects ordinary external hyperlinks
as well, deliberately favoring conservative admission over compatibility.
Tests cover ordinary DOCX and external root/part relationships. This is not
exhaustive internal-target integrity validation or an OS network sandbox.
CI pending.

Parser CI #205 passed relationship policy. ZipDirectoryGuard checks ordinary
single-disk ZIP directory bounds, counts, unique local offsets, matching raw
names, flags and compression methods, and local CRC/size fields when no data
descriptor is used. ZIP64 and encrypted entries are rejected. The streaming
expansion guard checks the directory count. Tests cover mismatches and missing
directories. This is partial structural validation: descriptor consistency,
complete entry-range equivalence and parser differentials require further
qualification. CI pending.

Parser CI #206 passed the initial ZIP directory guard. The follow-up
checks 32-bit data descriptors against central-directory CRC and sizes,
and requires contiguous, non-overlapping local-entry ranges from offset zero
to the central directory. Tests cover descriptor mismatch and unreferenced
bytes. The policy deliberately rejects padded archives and ambiguous signed
versus unsigned descriptors. Parser differential and resource qualification
remain necessary. CI pending.

Parser CI #207 passed the ZIP descriptor and range checks. Office coverage
now exercises DOCX/XLSX/PPTX via the real supervised child JVM, including
misleading file metadata, cached formula values, truncation and recovery
after malformed input. Maven tests emit POI-generated fixtures under the
parser module target directory; the standalone smoke script requires these
fixtures from a preceding clean verify and checks all three formats via
java -jar with a 128 MiB heap. This tests packaging and protocol behavior,
not OS containment or broad Office compatibility. CI pending.

### OS isolation contract

CI #209 passed both full build and parser jobs. ProcessIsolation and
ProcessSandbox define trusted launch and verified whole-workload termination;
IsolationPolicy carries mandatory numerical resource budgets. The explicit
ProcessSupervisor.isolated factory does not fall back to direct launch when
isolation fails and disables the supervisor after failed isolated startup or
cleanup. The original constructor remains experimental and uncontained.
No Linux provider, sandbox verification, server activation or production
qualification is introduced. Provider cleanup must be bounded and verified;
launch itself remains synchronous and the cleanup budget is separate from
execution. Regression tests cover unavailable isolation and invalid budgets.
CI pending.

Parser CI #210 passed isolation contract tests; full build was still running.
SystemdIsolationProfile defines an immutable candidate system-service profile
and renders numeric limits from IsolationPolicy. Unit tests check resource
mapping and mandatory settings. See [Linux parser isolation](parser-isolation.md)
for privilege, filesystem, IPC, seccomp and runtime qualification requirements.
No launcher, privileged service creation or production activation is provided.
CI pending.

Parser CI #211 passed the profile tests. LinuxProcessIsolation now restricts
admission to an exact deployment-configured command, working directory and
resource policy on Linux. Its internal VerifiedLauncher receives only the
fixed policy, not caller command arguments. Tests cover refusal before launch,
launcher failure and missing sandbox handles. The launcher contract is a
trusted boundary, not actual runtime attestation; no concrete launcher or
OS containment is implemented. No server activation. CI pending.

Parser CI #212 passed Linux adapter admission tests. SystemdProcessSandbox
adds a lifecycle adapter around a trusted UnitController and protocol transport.
Cleanup invokes the controller even after transport exit, verifies transport
termination within the remaining budget, and becomes idempotent only after
success. Failed verification is propagated. Tests use simulated controllers
and processes; no real systemd controller, execution identity attestation or
OS containment is implemented. Controller deadlines remain contractual.
CI pending.

Parser CI #213 passed simulated sandbox lifecycle tests. CgroupUnitController
adds bounded cgroup.events reads and polls populated until zero within the
remaining cleanup budget. Missing, malformed and duplicate populated status
fail closed. The stop action remains deployment-owned and must authenticate
unit identity, prevent repopulation and retain the cgroup until verification.
The tests use ordinary temporary files, not a real cgroup. Synchronous kernel
reads and stop-action deadlines are not forcibly bounded by this adapter.
Concrete privileged launcher, identity verification and real Linux qualification
remain open. CI pending.

## 8.5 Experimental ClamAV adapter

Added independent riddler-processing-clamav module and SPI provider. Fixed IPv4
loopback endpoint, configurable PORT, bounded complete input staging, INSTREAM
framing, strict NUL-terminated verdict parsing and socket deadline watchdog.
Only recognized OK and FOUND responses produce verdicts; errors fail closed.
No signature text persisted. Server packaging remains disabled. Real clamd
qualification, wire integration tests, cancellation during staging, scanner
identity/version reporting and resource review remain open. CI pending.

CI #215 passed both full and parser builds. ClamavWireTest exercises actual
loopback TCP framing, multi-chunk complete content transfer, CLEAN/INFECTED
mapping, error responses and premature EOF against a simulated scanner.
Actual clamd service configuration and engine behavior remain unqualified;
this is protocol integration coverage only. CI pending.

## 8.6 Processing query API

Added a read-only storage capability and secured query service, wired into
local and remote CAS runtime and authenticated HTTP only. GET
/api/v1/files/{id}/processing requires files:read and the configured tenant,
returns up to 16 projected jobs including available observations, omits
worker claim tokens and tenant IDs, and disables response caching. Visibility
is checked before and after the query; concurrent deletion is not a single
transactional snapshot. No processor activation. API and CAS integration
regression coverage remains to be added; CI pending.

ProcessingHttpTest exercises the new route with a real Javalin HTTP server
and simulated storage/authentication: missing/invalid credentials, foreign
 tenant, missing permission, authorization before UUID parsing/storage access,
response projection, pagination, no-store and deletion visibility. Real JWT
and PostgreSQL composition coverage for the new route remain open. CI pending.

## 8.7 Scheduler telemetry

CAS runtime registers riddler.processing.tick timers with three fixed outcomes:
idle, handled, error. Handled means a claimed job was processed or a failure
transition attempted; it is not a successful verdict counter. No file or tenant
labels. Metrics failures cannot stop the polling loop. Unit coverage added;
CI pending. Durable transition metrics and deployment qualification remain open.

Worker transition counters record confirmed complete/retry/failed outcomes,
fenced writes and repository exceptions. Repository exceptions may represent
ambiguous commits and are not counted as confirmed transitions. Expired claims
marked terminal by repository recovery are not included. Counters are process-local,
not a durable audit ledger. No identifiers in labels. CI pending.

CI #220: parser passed; full build failed compiling the metrics test because
SimpleMeterRegistry is not AutoCloseable in the selected version. Replaced
try-with-resources with explicit finally cleanup. Added regression assertions
for worker completion/retry telemetry and scheduler recovery/drain despite
throwing instrumentation. New CI pending.

## Live ClamAV qualification gate

Added opt-in ClamavLiveTest using benign bytes and the harmless standard
EICAR test string. The manually dispatched ClamAV qualification workflow
installs the Ubuntu packaged scanner, updates signatures, binds clamd to
IPv4 loopback, waits for PING and runs the adapter module tests. This gate
requires network access to package and signature mirrors. It is not executed
by ordinary Maven builds unless RIDDLER_CLAMD_LIVE_PORT is set. No production
scanner configuration or server packaging is enabled. Live run not yet verified.
