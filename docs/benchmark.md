# Upload benchmark (initial harness)

Run on Linux with JDK 21, Maven and Docker. From the repository root:

    mvn -pl riddler-integration-tests -am test -Dtest=UploadBenchmarkTest -Dsurefire.failIfNoSpecifiedTests=false -Driddler.benchmark=true -Dbench.bytes=4096 -Dbench.workers=4 -Dbench.operations=100 -Dbench.duplicates=50 -Dbench.seed=42

The opt-in test provisions a disposable PostgreSQL 17 container and local
temporary CAS root. It never uses an existing deployment. Default CI runs only
a small filesystem correctness smoke; it has no performance threshold.
The benchmark is closed-loop, direct FileStorage upload only. A fixed-size
worker pool limits concurrent requests. Payload generation is outside individual
latency samples but inside wall-clock throughput. Warmup leaves records in
the same namespace with a separate seed. The duplicate flag denotes a selected
shared payload, not an observed deduplication hit; the first shared upload is
necessarily new. Short runs with fewer than 100 operations do not necessarily
match the configured duplicate percentage (selection uses index modulo 100).
Use multiples of 100 for comparisons.

Raw samples are written to riddler-integration-tests/target/benchmark-upload.csv.
The console reports successes, elapsed time, logical MiB/s, successful requests/s,
and successful-operation nearest-rank p50/p95/p99. Failures are separately marked.
Record commit, CPU, filesystem, PostgreSQL image ID, JVM and heap alongside results.
Use identical settings and sufficient repetitions for comparisons. Large workloads
consume real temporary disk; choose operation counts accordingly. The harness
does not measure allocation, database waits, peak disk, open-loop saturation,
HTTP or mixed workloads yet. No measured baseline or speedup is claimed.
