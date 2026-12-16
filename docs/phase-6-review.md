# Phase 6 review — initial findings

CI #95 passed, including bucket versioning policy tests. Benchmark run
49648199660 passed. The S3 adapter remains isolated behind BlobStore; the
composition layer reuses CAS runtime and coordinator. No second dedup engine.

## Findings and follow-up gates

- Medium: failed stage deletion releases its admission permit; repeated failures
  can accumulate local files beyond the active staging budget. Fail closed on
  local stage cleanup failure, retain diagnostic cause, require exclusive
  recovery/restart. Test this before merge.
- Medium: reconciliation repeatedly scans all permanent CLEANED rows, with
  two remote calls per delete (HEAD and DELETE). Cost grows with history.
  Measure sweep duration/backlog and expose separate reconciliation metrics.
  Do not compact tombstones without a proven late-operation fence.
- Medium: runtime shutdown currently stops workers sequentially; if one fails
  to stop, the other may remain scheduled. Stop both even on failure, retain
  coordinator ownership until both have stopped. Add regression coverage.
- Operational: local ownership does not fence another host. Namespace markers
  identify storage but are not locks. Dedicated trusted single-host deployment
  only. No HA or automatic failover.
- Qualification: actual network partition/dropped response, coordinated restore,
  remote HTTP packaged end-to-end, dependency vulnerability/license review,
  image digest pin and lifecycle/IAM controls remain outstanding.
- Performance: see phase-6-performance-results.md. No default changes.

This is an initial review, not final release approval.

## Implemented corrections

CI #98 and #99 passed after fixing the metrics regression test compilation.
Stage cleanup failure now latches upload rejection until restart; deterministic
regression coverage verifies no additional staging or remote calls. Both
maintenance stops are attempted and coordinator ownership is retained if a
stop fails. Separate remote reconciliation timers and counters are covered by
regression tests. Sustained sweep backlog/cost measurement remains outstanding.

Dependency inventory and report-only scanning completed in run 49656553274.
Detailed CVE and transitive license review remains pending; a successful scan
execution is not a clean vulnerability result. See dependency-review.md.

## Final experimental feature review

CI #104 passed full Maven verify and packaged smoke, including all 12
architecture rules, HTTP integration, real SeaweedFS adapter tests, CAS-S3
migration and reconciliation. Two opt-in benchmark tests were skipped by
standard CI as designed; the earlier 72-scenario comparison passed separately.
Javalin 7.3.0 replaces Javalin 6 and uses Jetty 12; storage modules are unchanged
by that migration. Dependency scan run 49731300244 reports zero Maven findings
versus 73 initially. Container scan still reports 33 medium/low/unknown findings.

Ready for review as an opt-in experimental single-host feature, not production.
No merge approval implied. Actual network partitions, coordinated restore,
remote packaged HTTP end-to-end testing, sustained reconciliation cost,
container security and distributed fencing remain explicitly unqualified.
Authentication/authorization is required before untrusted exposure (phase 7).
