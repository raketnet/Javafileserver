# ADR 0007 — Durable, isolated content processing

Status: Accepted for implementation; experimental scope.

## Context

Riddler stores immutable bytes in tenant-scoped CAS generations. A logical file
may share content with other files, but authorization and deletion apply to its
logical identity. Parsers and scanners process hostile input and must not extend
the storage transaction, hold database locks during I/O, or change original bytes.

## Decision

Introduce a separate processing subsystem. Core contracts are dependency-free;
trusted processor factories are discovered at startup through a dedicated SPI.
Tika and ClamAV are optional adapters, never dependencies of storage or core.
Do not load arbitrary customer-supplied executable plugins at runtime. In-process
Java interfaces are not a security sandbox.

Initial job identity is (tenant, logical file ID, processor ID, processor
configuration revision). Use logical identity rather than physical blob ID to
avoid cross-file authorization leakage and avoid assuming cached scan results
remain valid after engine/signature updates. Results include processor/version
and observation time. No automatic deduplication of results in this phase.

A durable job record must be created in the same PostgreSQL transaction as CAS
publication (including deduplicated attachment) when processing is enabled.
Never enqueue only after the upload response or rely on an in-memory queue.
Existing publication receipts and retries must not duplicate jobs. Deletion
atomically cancels outstanding jobs and hides results; a late completion cannot
resurrect deleted files. Existing files are not implicitly backfilled.

Workers claim bounded batches using atomic lease transitions and a unique
attempt/fencing token. Processing happens outside transactions, with content
opened via the existing tenant-bound reader lease mechanism. Close input on
success, failure or cancellation. Only the current claim for a visible file
may publish a result. Lease expiry permits retry; at-least-once execution,
not exactly-once. Bounded attempts/backoff and terminal failure are explicit.
No worker may directly manipulate storage, catalog or another job.

Result state is distinct from malware verdict: pending, running, retry,
completed, failed or cancelled do not imply clean. A clean verdict is valid
only for the exact scanner attempt and policy revision, after scanning the
complete input successfully. Timeout, truncated stream, size limits,
unavailable scanner or unknown response are never clean.

Phase 8 initially records advisory scan results. It does NOT implement a
quarantine/download gate or certify files safe. No malware prevention claims.
A deployment requiring malware gating must not expose unscanned files; such a
gate requires its own ADR, authorization model and atomic visibility rules.
Do not introduce a hidden behavioral change to existing upload/download.

Bound worker concurrency, input bytes, output size, processing duration and
retry rate. A Java timeout cannot forcibly stop arbitrary parser code;
untrusted parsing requires a separately supervised process with enforced OS
resource limits before production approval. ClamAV transport must be trusted
and isolated; no public daemon or unauthenticated remote endpoint exposure.

## Consequences

CAS publication and deletion will require an optional transactional processing
outbox implementation. Keep SQL in the PostgreSQL adapter, orchestration in
service, and dependency construction in composition. Legacy providers remain
unchanged; processing-enabled startup must reject unsupported providers.
No public processing API until tenant-scoped authorization and deletion races
are tested. Default processing disabled. Existing CAS consistency, reader
leases, ownership and recovery invariants must remain intact.

No third-party dependency is adopted by this ADR. Review license, maintenance,
vulnerabilities, resource limits and protocol compatibility before each adapter.

## Schema refinement

Cancellation on deletion uses a cascading foreign key to the live tenant/file
reference: jobs and their results are removed atomically instead of retaining
cancelled rows. Completion must update an existing current claim, never insert.
Published file identities remain permanently reserved by CAS receipts. This
avoids retaining extracted metadata after logical deletion; no cancellation
audit history is promised.
