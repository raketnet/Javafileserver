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
