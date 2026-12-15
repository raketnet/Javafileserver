# Admission sweep

Dedicated workflow varies 2/4/8/16 workers and matching admission caps,
1/10 MiB payloads, unique/all-duplicate selection, two repetitions, 100 uploads
per scenario. 32 scenarios. Existing upload defaults are unchanged. This
closed-loop sweep does not test rejection under offered load above the cap.

The benchmark records process CPU nanoseconds and Linux /proc/self/io
counter deltas around the workload, outside scrape calls. Missing counters
are omitted, not substituted with zero. These counters include JVM threads,
hashing, runtime overhead, page cache interactions and benchmark payload
generation. They exclude PostgreSQL's separate process and do not establish
device utilization, fsync latency or CPU hotspots. For causal profiling,
follow with JFR and host-level disk metrics on controlled hardware.

Raw samples, stage summaries and process counters are retained in CI artifacts.
No throughput target or production admission change before measured results.
