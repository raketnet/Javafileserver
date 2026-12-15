# Paired local CAS versus CAS-S3 upload benchmark

Reuse the phase 5 UploadBenchmark harness and identical payload generation,
warmup, seed and admission settings. Select bench.profile=cas (default) or
cas-s3. Each scenario provisions a fresh PostgreSQL 17 database and local
root; remote scenarios additionally use SeaweedFS 4.57 with local Docker
networking. No changes to server defaults. The opt-in workflow runs 72
scenarios (36 workload combinations, two profiles) of 100 measured uploads
each, 4 KiB/1 MiB/10 MiB, 1/4/8/16 workers, 0/50/100% duplicate selection.
The first common payload creates a physical object, so duplicate selection
is not identical to actual deduplication hits.

Results: raw per-operation CSV, throughput, latency percentiles, JVM process
CPU and Linux process I/O deltas, before/after Micrometer scrapes and stage
summary. Timing is closed-loop direct FileStorage save, not HTTP. Local and
remote calls run sequentially on one runner, always local first; ordering
and shared runner variability are limitations. JVM I/O is not S3 wire bytes,
container CPU or physical disk usage. No WAN, sustained backlog, download,
or independent reconciliation-cost measurements in this first comparison.
No latency thresholds; all measured saves must succeed. The workflow timeout
can leave partial artifacts. Do not claim production results before measurement.
