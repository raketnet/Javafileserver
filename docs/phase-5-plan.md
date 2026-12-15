# Phase 5 — Consistency & Performance

Baseline: master 4cb41f1 (phase 4 merged, post-merge CI #51 passed).
The default profile is unchanged. CAS remains experimental single-host storage.

| Step | Scope | Gate |
|---|---|---|
| 5.1 | ADR and baseline workload design | Reproducible measurements, explicit invariants |
| 5.2 | Baseline benchmark harness | Raw results and documented environment |
| 5.3 | Bounded admission and lifecycle permits | Limit, interruption and shutdown tests |
| 5.4 | Parallel candidate streaming | Slow-upload and concurrent same-content tests |
| 5.5 | Generation pins and publication contention | Preserve retirement and recovery invariants |
| 5.6 | PostgreSQL query/lock analysis | Explain plans, contention evidence, race tests |
| 5.7 | Paged recovery and backlog controls | Restart and large-backlog tests |
| 5.8 | Metrics and load testing | Throughput, tail latency, memory and cleanup measurements |
| 5.9 | Review and documentation | Compare baseline, regression, known limitations |
| 5.10 | CI and merge | Full verification and explicit merge gate |

## Benchmark matrix

Use identical JVM, PostgreSQL, disk, file sizes and upload limits for baseline
and optimized runs. Record hardware, Java version, heap, workload seed, commit,
warmup, duration and concurrency. Measure direct FileStorage and HTTP separately.

- Payloads: 4 KiB, 1 MiB, 16 MiB (within default 25 MiB limit).
- Concurrency: 1, 4, 16, 32; vary duplicate ratio 0%, 50%, 100%.
- Mixed operations: upload, download, metadata, delete and cleanup.
- Slow/blocked input and failed input scenarios for deterministic isolation tests.
- Observe temporary candidate bytes and pending cleanup during sustained load.

Start with a standalone opt-in integration/load harness, not a flaky timing
assertion in CI. Evaluate JMH for isolated hashing/comparison microbenchmarks.
Use open-loop load for saturation/latency measurements where practical, and
report offered and achieved rate, errors and queueing. Closed-loop results
must be labeled. CI smoke tests verify harness correctness, not target latency.

Measured results are in [performance results](phase-5-performance-results.md) and [mixed workload results](cas-mixed-benchmark.md). The actual larger payload is 10 MiB. HTTP/open-loop and sustained capacity qualification remain outstanding; no universal speedup is claimed.
Security, distributed fencing and production readiness remain later phases.
See [ADR 0004](adr/0004-bounded-concurrency.md).
