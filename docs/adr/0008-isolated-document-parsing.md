# ADR 0008 — Isolated document parsing

Status: Proposed for experimental implementation; production activation blocked.

## Decision

Keep document extraction outside the server JVM. The existing processor SPI
remains the application boundary. Introduce a reusable process supervisor
without dependencies on Tika, storage, HTTP or PostgreSQL. The Tika adapter
owns protocol mapping; the child owns parser dependencies. Do not package
the child parser libraries into the server distribution.

Use one supervised child per attempt initially. No shell interpolation,
user-controlled executable paths, filenames or command arguments. Launch
only an operator-provisioned trusted executable with a minimal environment.
Never send database credentials, tenant IDs, original paths or storage
credentials to the child.

## Protocol v1

Use stdin for a binary frame: four ASCII bytes RDP1, followed by a signed
64-bit big-endian nonnegative content length, followed by exactly that many
bytes and EOF. Reject invalid headers, over-budget lengths, short reads and
trailing bytes. No filename or declared MIME hint. Child stdout is reserved
for a single response: RDP1, a signed 32-bit big-endian nonnegative UTF-8
payload length, exactly that many bytes of JSON, then EOF. Reject invalid
UTF-8, duplicate or unknown fields, malformed JSON, extra frames and nonzero
exit status. JSON fields are detectedMimeType, text and truncated; validate
types and map only approved fields to ProcessingResult. NOT_APPLICABLE only.
Never treat parser output as executable instructions or a malware verdict.

Initial proposed budgets: input 25 MiB, encoded response 32 KiB, text 4096
UTF-16 units, MIME 256 units, stderr discarded, wall deadline 30 seconds,
child JVM heap 128 MiB. Keep core result and database limits authoritative.
Reject oversize input before launching. No embedded document recursion,
OCR or external resource fetching in the initial extraction scope.

## Lifecycle and isolation

Drain stdout concurrently with stdin transfer; never buffer unlimited output.
Deadline covers launch, transfer, parsing and response. Close pipes and
terminate the child on failure, timeout or interruption; restore interrupt
status and do not publish partial results. A blocking caller-owned content
stream may not be interruptible: qualify cancellation and cleanup with the
actual CAS readers before enabling runtime use. Confirm child exit and
supervisor task termination before releasing capacity. A lease is not a
process deadline. Keep total processes bounded by configured worker slots.

Java ProcessBuilder, heap flags and ProcessHandle descendant enumeration
are not security isolation. Production requires a separately qualified
OS containment boundary: unprivileged identity, no network, read-only
runtime, private bounded scratch space, no host secrets or storage mounts,
CPU/memory/PID quotas, and termination of the whole containment group.
Do not claim containment based only on JVM heap or best-effort child kill.

## Exit evidence

Protocol tests: malformed and oversized frames, truncated data, strict
UTF-8/JSON, exact EOF, nonzero exits, stderr flood. Supervisor tests:
blocked pipes, timeout, interruption, concurrent slots, cleanup and
child termination. Integration: real extraction fixtures, CAS reader
cancellation, tenant isolation and deletion fencing. Qualify OS sandbox
and dependency scan separately before production use.

No new public API or automatic enablement. Until qualification, the existing
prefix MIME observation is the only implemented Tika capability.
