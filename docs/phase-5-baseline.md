# Initial CAS baseline

Source: GitHub Actions run 49561293929, commit d706dc6b8603b62adf127c606d0a451935908ff2.
Closed-loop direct FileStorage, 4 KiB, 100 operations per scenario, seed 42,
Java 21.0.13.1, 4 reported CPUs, maximum JVM heap 4190109696 bytes.
All nine scenarios completed with 100 successful uploads each.

| Workers | Duplicate selection % | req/s | MiB/s | p50 ms | p95 ms | p99 ms |
|---:|---:|---:|---:|---:|---:|---:|
| 1 | 0 | 228.37 | 0.89 | 3.900 | 6.007 | 19.381 |
| 1 | 50 | 80.30 | 0.31 | 3.696 | 72.072 | 180.525 |
| 1 | 100 | 204.07 | 0.80 | 3.359 | 8.051 | 19.326 |
| 4 | 0 | 152.82 | 0.60 | 15.246 | 53.808 | 211.510 |
| 4 | 50 | 253.31 | 0.99 | 13.714 | 32.775 | 50.723 |
| 4 | 100 | 257.27 | 1.00 | 13.584 | 30.923 | 39.616 |
| 16 | 0 | 201.06 | 0.79 | 63.931 | 161.547 | 184.594 |
| 16 | 50 | 156.28 | 0.61 | 67.480 | 133.588 | 280.476 |
| 16 | 100 | 207.65 | 0.81 | 72.019 | 129.717 | 156.192 |

Source logs and CSV artifacts: https://github.com/raketnet/Javafileserver/actions/runs/49561293929

Higher concurrency does not produce consistent throughput gains; median latency
increases. This is compatible with serialized uploads but does not isolate
lock contention from disk, database or runner variability. These are short
single-run observations, not production capacity or a statistically controlled
benchmark. Repeat with larger workloads, multiple repetitions and controlled
hardware before claiming speedup. No allocation, DB wait or mixed-workload data
has been collected.
