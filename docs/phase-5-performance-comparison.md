# Phase 5 performance comparison

Historical baseline: docs/phase-5-baseline.md (serialized CAS).
The updated dedicated workflow repeats the identical 4 KiB, 100 operations,
seed 42, 1/4/16 workers and 0/50/100% duplicate selection matrix twice.
It also explores 4 KiB, 1 MiB and 10 MiB at 8 and 32 workers with the same
duplicate selections, once per scenario. This is a staged matrix, not a full
factorial design. Each invocation provisions disposable storage.

Compare successful requests/s, logical MiB/s and p50/p95/p99 per matched
scenario. Report both repetitions, not only the best run. Raw CSV and logs
are retained even when a run fails; failed or incomplete scenarios must not
be silently excluded. No performance threshold or speedup claim yet.

Hosted CI hardware and filesystem variability, newly introduced telemetry
overhead, small sample sizes and closed-loop load limit inference. The historical
baseline has only one repetition. For a stronger comparison run both commits
on the same dedicated host in alternating order with larger sample sizes.
The current harness does not collect Prometheus or PostgreSQL lock-wait data;
those are separate next steps. No caching decision based solely on these uploads.
