# Phase 9 storage qualification

Source: [storage baseline run 50112049580](https://github.com/raketnet/Javafileserver/actions/runs/50112049580), commit e27d03a. All 32 scenarios and 3,200 measured uploads passed. Java 21.0.13.1, four CPUs, 512 MiB maximum heap, PostgreSQL 17, SeaweedFS 4.57 on the same host. Two trials, reversed profile order. Historical phase 6 measurements are not controlled before/after comparisons.

## Raw trial summaries

| Profile | Bytes | Workers | Duplicate % | Trial | MiB/s | P50 ms | P95 ms | P99 ms |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| cas | 1048576 | 4 | 0 | 1 | 339.10 | 10.582 | 20.075 | 23.321 |
| cas | 1048576 | 4 | 0 | 2 | 353.42 | 10.253 | 18.345 | 20.638 |
| cas | 1048576 | 4 | 100 | 1 | 314.00 | 10.877 | 25.367 | 27.324 |
| cas | 1048576 | 4 | 100 | 2 | 317.46 | 11.118 | 21.976 | 39.831 |
| cas | 1048576 | 8 | 0 | 1 | 315.70 | 22.942 | 47.866 | 55.488 |
| cas | 1048576 | 8 | 0 | 2 | 303.52 | 24.909 | 48.673 | 56.517 |
| cas | 1048576 | 8 | 100 | 1 | 284.25 | 23.721 | 55.970 | 75.979 |
| cas | 1048576 | 8 | 100 | 2 | 293.02 | 24.020 | 53.546 | 70.111 |
| cas | 10485760 | 4 | 0 | 1 | 275.91 | 171.283 | 249.793 | 266.164 |
| cas | 10485760 | 4 | 0 | 2 | 271.37 | 178.255 | 218.726 | 224.171 |
| cas | 10485760 | 4 | 100 | 1 | 270.80 | 160.065 | 265.389 | 275.502 |
| cas | 10485760 | 4 | 100 | 2 | 277.66 | 177.486 | 219.772 | 234.725 |
| cas | 10485760 | 8 | 0 | 1 | 271.34 | 328.934 | 479.865 | 505.240 |
| cas | 10485760 | 8 | 0 | 2 | 242.16 | 366.855 | 557.536 | 601.997 |
| cas | 10485760 | 8 | 100 | 1 | 269.76 | 343.220 | 428.624 | 477.590 |
| cas | 10485760 | 8 | 100 | 2 | 250.69 | 367.844 | 537.113 | 599.118 |
| cas-s3 | 1048576 | 4 | 0 | 1 | 114.67 | 32.442 | 50.618 | 63.678 |
| cas-s3 | 1048576 | 4 | 0 | 2 | 119.46 | 30.647 | 47.386 | 57.551 |
| cas-s3 | 1048576 | 4 | 100 | 1 | 78.74 | 48.383 | 73.871 | 79.272 |
| cas-s3 | 1048576 | 4 | 100 | 2 | 80.31 | 46.133 | 77.903 | 94.486 |
| cas-s3 | 1048576 | 8 | 0 | 1 | 103.59 | 70.143 | 123.852 | 139.204 |
| cas-s3 | 1048576 | 8 | 0 | 2 | 112.92 | 68.496 | 119.064 | 133.254 |
| cas-s3 | 1048576 | 8 | 100 | 1 | 81.82 | 87.189 | 182.732 | 205.713 |
| cas-s3 | 1048576 | 8 | 100 | 2 | 82.70 | 86.925 | 162.787 | 215.621 |
| cas-s3 | 10485760 | 4 | 0 | 1 | 203.61 | 183.515 | 240.719 | 290.791 |
| cas-s3 | 10485760 | 4 | 0 | 2 | 211.79 | 179.930 | 215.545 | 258.426 |
| cas-s3 | 10485760 | 4 | 100 | 1 | 160.79 | 218.418 | 458.174 | 469.779 |
| cas-s3 | 10485760 | 4 | 100 | 2 | 143.78 | 238.135 | 488.040 | 627.362 |
| cas-s3 | 10485760 | 8 | 0 | 1 | 206.14 | 383.749 | 492.909 | 516.329 |
| cas-s3 | 10485760 | 8 | 0 | 2 | 218.00 | 353.310 | 488.714 | 537.771 |
| cas-s3 | 10485760 | 8 | 100 | 1 | 178.48 | 437.795 | 689.075 | 761.515 |
| cas-s3 | 10485760 | 8 | 100 | 2 | 173.02 | 433.211 | 708.216 | 789.346 |

## S3 comparison kernel

[Run 50113644931](https://github.com/raketnet/Javafileserver/actions/runs/50113644931), commit 9e66a53, passed 360 measured comparisons. Median of three trial summaries:

| Buffer KiB | P50 ms | P99 ms | Caller allocated bytes/op |
| ---: | ---: | ---: | ---: |
| 8 | 14.089 | 16.532 | 180841 |
| 32 | 12.773 | 16.030 | 229655 |
| 64 | 12.701 | 15.306 | 295241 |
| 256 | 12.469 | 17.061 | 688229 |

P99 is the maximum of each 30-sample trial. Caller allocation excludes other SDK threads. The 64 KiB candidate warrants testing, not automatic adoption. Preserve exact byte comparison and size validation. No target network or physical disk guarantee. Full/parser #285 and filesystem #27, CAS #26, CAS-S3 #22 passed.

## Current mixed local CAS workload

[Run 50114888282](https://github.com/raketnet/Javafileserver/actions/runs/50114888282) at 039881c passed all nine scenarios, 9,000 composite operations, 1 MiB hot content. Selected 20% write results (sum of per-operation rates, rounded):

| Workers | Composite ops/s | Save-delete P99 ms | Download P99 ms | Find P99 ms |
| ---: | ---: | ---: | ---: | ---: |
| 4 | 474.20 | 81.771 | 55.168 | 8.130 |
| 8 | 474.72 | 130.258 | 61.913 | 14.564 |
| 16 | 444.80 | 290.341 | 136.271 | 49.051 |

Four workers are a reasonable tuning starting point for this runner. No
material throughput gain at eight; tail latency rises. At sixteen the
throughput falls. This repeats the qualitative phase 5 observation, not a
controlled historical comparison. No caching or admission default change.
The mixed workload does not establish remote or HTTP performance.
Full #286 failed dependency resolution (Maven Central HTTP 429); retry
requested, parser passed.

## Whole-path buffer A/B decision

[Run 50115949845](https://github.com/raketnet/Javafileserver/actions/runs/50115949845) at 155ba7f passed all 800 measured uploads. Mean of two trial summaries (not pooled percentiles):

| Profile | Buffer KiB | MiB/s | P50 ms | P99 ms |
| --- | ---: | ---: | ---: | ---: |
| CAS | 8 | 434.785 | 92.312 | 158.214 |
| CAS | 64 | 431.425 | 95.499 | 157.632 |
| CAS-S3 | 8 | 130.900 | 276.733 | 737.223 |
| CAS-S3 | 64 | 132.015 | 275.027 | 848.832 |

Retain 8 KiB: the isolated kernel gain does not translate into a compelling
whole-path benefit. S3 throughput improves only 0.85% while mean trial P99
increases 15.1%; two trials and noisy tails cannot establish regression
significance. No configuration surface or runtime tuning justified.
Phase 9.5 exploratory storage qualification complete; target deployment
capacity and cold/network storage qualification remain open.
