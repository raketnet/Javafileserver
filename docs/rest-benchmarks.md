# REST lifecycle workload

Run only against a disposable, isolated loopback server and namespace.
The initial k6 smoke workflow uses the packaged Java 21 server and the
filesystem development provider, four virtual users, five iterations each,
and 4 KiB / 1 MiB payloads. Normal functional CI runs separately.

```sh
BASE_URL=http://127.0.0.1:7070 FILE_BYTES=1048576 VUS=4 ITERATIONS=20 \
  k6 run --summary-export=rest.json benchmarks/rest/lifecycle.js
```

Each closed-loop iteration uploads unique synthetic content, validates metadata
and SHA-256, downloads and verifies bytes, lists a bounded page, deletes and
checks absence. Failures cause a nonzero run result. Cleanup is best effort;
destroy the disposable namespace after a run. Operation names are stable
rather than per-ID metric tags. Client fixture generation and checksum checks
are outside HTTP request timing but affect achieved lifecycle throughput.

Optional JWT_TOKEN supplies a trusted test token to requests; secured CAS and
CAS-S3 provisioning, tenant isolation tests, duplicate workloads, resource
sampling and sustained-load scenarios remain separate work. Do not expose
development mode or use production credentials. This is a closed-loop
correctness smoke, not an open-loop capacity or SLA measurement.
