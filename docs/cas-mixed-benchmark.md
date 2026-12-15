# Mixed workload benchmark

Admission sweep run 49588650307 completed successfully, as did CI #71.
For 10 MiB unique content, 8 workers delivered 193.81–196.97 MiB/s,
versus 193.38–195.26 at 16; p99 was 570–619 ms versus 1169–1595 ms.
Keep admission configurable; 8 is a tuning candidate, not a universal default.

The mixed benchmark uses one stable preseeded payload, 4/8/16 workers,
1 MiB, 1000 closed-loop operations, 0/20/50% save-delete pairs and an
approximately equal split of remaining operations between full downloads
and find. Save-delete is one composite operation, not a single request.
Every upload uses the stable content (deduplication hit); the stable file
is never deleted, so read failures are not expected. Downloads verify bytes
in the timed interval. GC runs every 100 ms and can clean retired candidates.
This measures hot-content reads with concurrent metadata mutation and
candidate I/O, not cold reads, unique mixed uploads or HTTP/network latency.
Raw samples and per-operation percentiles are retained. The filesystem
smoke is part of normal CI; CAS workload is opt-in. No caching conclusion
until measurements are available.

## Measured results and caching decision

Source: https://github.com/raketnet/Javafileserver/actions/runs/49590386439
CI #72 and all nine mixed scenarios passed (9000 composite operations).

Read-heavy workload (20% save/delete, 40% download, 40% find):

| Workers | Total composite ops/s | Write pair p99 ms | Download p99 ms | Find p50 ms | Find p99 ms |
|---:|---:|---:|---:|---:|---:|
| 4 | 579.72 | 77.745 | 35.269 | 0.487 | 5.794 |
| 8 | 564.15 | 114.119 | 39.055 | 0.534 | 28.236 |
| 16 | 541.17 | 228.679 | 85.502 | 0.689 | 48.072 |

Read-only find p50 was 0.445/0.336/0.544 ms at 4/8/16 workers;
find p99 was 6.663/14.881/33.533 ms. Under 50% writes, find p99
was 5.402/78.410/66.274 ms. No consistent throughput benefit from higher
concurrency in this hot-content workload.

Decision: defer Caffeine. The median metadata latency is low, while tail
latency increases with concurrency. Profile coordinator monitor wait and
cleanup before considering cache invalidation complexity. This single-run
hot-key workload cannot establish cold-read or large-catalog behavior or
isolate the cause of tail latency. No universal admission default change.
Use 4–8 workers as a tuning starting point on comparable hardware, not a
production capacity guarantee. Final architecture review remains pending.
