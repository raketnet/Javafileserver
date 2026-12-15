# ADR 0004: Bounded upload concurrency and explicit lifecycle gates

Status: Proposed for phase 5. No runtime change in this commit.

## Context

Phase 4 CAS holds the coordinator monitor over the entire upload, including
client input, hashing, candidate persistence and deduplication comparison.
It serializes unrelated uploads, metadata calls and maintenance. PostgreSQL
catalog mutations also take a single advisory transaction lock. Correctness
is established by the current regression tests; throughput is not measured.

## Decision and sequencing

Measure the existing implementation first. Use a reproducible workload with
distinct and identical content, slow input, mixed downloads/deletes and cleanup.
Report throughput, p50/p95/p99 latency, allocation and peak memory where measured,
database wait time and cleanup backlog; no assumed performance gains.

First introduce bounded upload admission and explicit in-flight operation
tracking. Reserve and persist an isolated immutable candidate outside the
coordinator monitor, with the lifecycle permit held until publication or
compensation finishes. Admission must reject or time out before allocating a
candidate. Do not hold a database connection over client input. Track limits
for both concurrent operations and potential temporary bytes; a file size
limit alone does not bound aggregate resource use.

Retain the existing serialized publication and comparison boundary initially.
A later optimization may compare outside it only while holding an explicit
physical-generation lease, and must recheck the active generation at commit.
A retired generation is never reattached. Reader lease acquisition, retirement
and cleanup eligibility must remain mutually coordinated.

Shutdown must stop new admissions, stop periodic maintenance, and wait for
in-flight uploads and reader leases before closing adapters and releasing
ownership. If a timeout occurs, retain resources/ownership and fail closed;
do not claim a stopped storage namespace while work continues. Do not wait
while holding the lock that permits an operation to finish.

Keep PostgreSQL's global transaction lock until tests and measurements justify
a replacement. If changed, document lock order and prove last-detach/attach,
same-key competing publication, unknown outcomes and tenant isolation with
real PostgreSQL concurrency tests. No transaction spans byte streaming.

## Recovery and resource constraints

Never reuse physical UUIDs. Conditional abandon must not remove committed
publication. A failed reservation can have an unknown outcome; only recover
it with exclusive ownership or explicit reconciliation. Runtime cleanup must
not abandon live reservations. Paged startup recovery and durable cleanup are
separate from operation/physical identity retention; do not prune tombstones
without preserving the non-reuse and receipt guarantees.

## Acceptance

- Regression suites remain green for all existing providers.
- Deterministic latch-based tests prove a blocked upload does not block unrelated
  operations, admission limits hold, and shutdown cannot race active work.
- Same-content races preserve one active generation and all logical references.
- Failure injection tests cover reservation, streaming, publication and cleanup.
- Compare baseline and optimized workloads under identical conditions.
- Document resource limits and limitations; no distributed ownership claim.

## Alternatives

An unbounded executor or virtual threads alone do not provide backpressure.
Per-content locks before hashing require pre-reading or replaying client input.
Removing the global database lock before measuring contention adds unnecessary
risk. Keep the existing local exclusive ownership and opt-in CAS profile.
