# Phase 5 measured upload results

Source: GitHub Actions run 49584384910, commit 4effd3522369883f6724af754ca170b176810160.
All 36 scenarios completed 100 successful operations each. Java 21.0.13.1,
4 reported CPUs, approximately 4 GiB maximum heap. Direct closed-loop uploads.

## Matched 4 KiB workloads

Requests per second; both new repetitions retained.

| Workers | Duplicate selection % | Historical | Current run 1 | Current run 2 |
|---:|---:|---:|---:|---:|
| 1 | 0 | 228.37 | 96.54 | 86.86 |
| 1 | 50 | 80.30 | 146.84 | 207.42 |
| 1 | 100 | 204.07 | 102.19 | 175.93 |
| 4 | 0 | 152.82 | 99.38 | 315.62 |
| 4 | 50 | 253.31 | 315.49 | 198.30 |
| 4 | 100 | 257.27 | 210.53 | 340.92 |
| 16 | 0 | 201.06 | 187.61 | 304.33 |
| 16 | 50 | 156.28 | 276.01 | 327.84 |
| 16 | 100 | 207.65 | 237.71 | 213.32 |

At 16 workers and 50% duplicate selection throughput is 1.77–2.10x the
historical single run. Other cases are mixed, particularly single-worker
unique uploads. Hosted runner variation prevents causal attribution.

## Larger workloads

| Bytes | Workers | Duplicate % | MiB/s | p99 ms |
|---:|---:|---:|---:|---:|
| 1048576 | 8 | 0 | 173.75 | 92.732 |
| 1048576 | 32 | 0 | 169.44 | 404.083 |
| 10485760 | 8 | 0 | 186.62 | 700.375 |
| 10485760 | 32 | 0 | 193.78 | 2593.187 |
| 10485760 | 8 | 100 | 172.44 | 858.324 |
| 10485760 | 32 | 100 | 185.74 | 3745.531 |

At 32 workers large uploads show markedly higher tail latency without
proportional throughput growth. Eight workers are a reasonable additional
tuning candidate, not an established production default.

## Follow-up measurement

The benchmark now optionally starts the loopback exporter and saves raw
Prometheus scrapes immediately after warmup and after the measured workload.
Workflow uses a fixed local port on its isolated runner. Subtract cumulative
counts and sums to derive measured-window average stage duration; do not
subtract percentile or max gauges. GC can run during the window. Stage times
overlap across workers and nested database timing, so sums are not wall time.
No read-cache recommendation from upload-only results.

Source: https://github.com/raketnet/Javafileserver/actions/runs/49584384910

## Automated stage summary

Run python3 scripts/summarize-cas-metrics.py benchmark-results against the
paired scrape artifacts. It emits per-scenario stage/outcome counts, cumulative
milliseconds and mean milliseconds for the measured window. Missing pairs,
changed series and counter resets fail explicitly. The workflow retains raw
scrapes alongside stage-summary.csv. Stage totals overlap; do not sum them
into an end-to-end latency breakdown. Zero observations have no mean.

## Instrumented results (run 49586514995)

All 36 scenarios completed 100 successful uploads each. CI #69 also passed.
Selected unique-content workloads, mean stage duration in ms (successful calls):

| Bytes | Workers | Candidate write | DB mutate | Advisory lock acquisition | DB read | MiB/s | p99 ms |
|---:|---:|---:|---:|---:|---:|---:|---:|
| 4096 | 8 | 0.709 | 1.845 | 0.582 | 0.273 | 1.49 | 43.450 |
| 4096 | 32 | 0.799 | 5.247 | 1.968 | 0.544 | 1.43 | 199.824 |
| 10485760 | 8 | 324.435 | 2.850 | 0.794 | 0.523 | 231.64 | 639.645 |
| 10485760 | 32 | 1318.879 | 19.163 | 13.455 | 0.782 | 207.04 | 2423.573 |

For 10 MiB with all selected duplicate payloads, candidate write mean is
282.203 / 1046.959 ms at 8 / 32 workers; compare mean is 4.813 / 16.618 ms.
Both scenarios acknowledge 99 attachments and one new publication.
For 1 MiB unique content, 8 / 32 workers achieve 313.30 / 259.53 MiB/s
with p99 61.576 / 260.099 ms.

Candidate write includes hashing, input transfer, scheduling and durable
filesystem publication; it is not isolated disk service time. DB lock timing
includes JDBC overhead and is nested in mutation timing. These measurements
are not additive or causal proof. Different runner performance is visible
across runs even with the same reported CPU count.

Decision: defer Caffeine and risky lock redesign until mixed read/write and
controlled profiling justify them. Prioritize a configurable admission sweep
at 2/4/8/16 workers for larger payloads, CPU/IO profiling, and bounded overload
behavior. Keep existing production defaults unchanged pending controlled tests.

Source: https://github.com/raketnet/Javafileserver/actions/runs/49586514995
