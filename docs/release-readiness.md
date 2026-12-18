# Release readiness checkpoint

Baseline: master merge 532f471 (PR #9). All six branch CI workflows
passed at a4ff645. This follow-up is prepared without build or test execution.
It is not a release approval. The existing Maven version 3.0.0-SNAPSHOT
is retained until a deliberate versioning decision; do not label it 1.0.

## Scope freeze
Retain Java 21, Maven, Javalin, explicit composition, core/service/SPI
boundaries, single coordinator and existing storage/security contracts.
No new backend, framework, distributed ownership or processor activation.

## Static review and outstanding evidence
- Core contracts and optional capability ports remain independent of HTTP,
  Micrometer and storage adapters; verify existing architecture tests again.
- Runtime composition owns registry, worker and adapter lifecycles.
  Keep HTTP shutdown ahead of storage closure and do not weaken ownership.
- CAS and CAS-S3 require coordinated offline backup and one active owner.
  Restore into an independent namespace; verify byte checksums and references.
- Request audit and error messages use bounded categories. Third-party logs,
  startup exception output, log retention and flood protection still need
  qualification; never treat diagnostic logging as compliance audit.
- JWT requires real issuer, TLS proxy and explicit authorization verification.
  Review dependency and image scans, SBOM, licenses and notices at exact release
  artifact digest; earlier scans are historical, not release approval.
- Parser and antivirus production activation remain excluded.
- Review actual diffs and execute full architecture/regression tests before
  approval; this document is a focused static readiness review, not a full audit.

## Qualification gates (not executed in this follow-up)

| Gate | Evidence required |
| --- | --- |
| Artifact | Exact commit, version, SHA-256, SBOM, license inventory, build provenance |
| Installation | RHEL target Java 21, unit verification, dedicated user, SELinux enforcing, permissions, filesystem durability |
| Upgrade | Staged version, stopped writers, matched backup, migration review, smoke tests and rollback drill |
| Security | Current dependency/image scan, real issuer/proxy, denied tenant and permissions, abuse limits, secret canaries in logs |
| Shutdown | Representative concurrent upload/download and worker load, SIGTERM, bounded drain, restart and integrity checks |
| Soak | 24h minimum, extend to 72h; fixed seed, mixed operation profile, latency and resource trends, no unexplained integrity failures |
| Recovery | Independent coordinated restore for each supported deployment profile, measured RTO/RPO |
| Performance | Raw samples, environment and repeatable results, acceptance thresholds agreed before run |
| Release | Approved version, release notes, checksums, distribution contents, operator sign-off |

Do not declare a gate passed without evidence. Production capacity, latency,
recovery objectives and resource ceilings must be agreed with deployment owner.
Record failures and deviations; no automatic waiver due to compute limits.

## Historical benchmark evidence
Phase 9 plan and storage results contain the detailed experiments. At one
million catalog operations, median deep OFFSET SQL execution was 808.616 ms
versus 0.247 ms for a known bounded cursor (run 50023414086); not HTTP latency.
The 8 KiB comparison buffer was retained after memory/filesystem/remote
experiments. Twelve deterministic crash boundary cases and offline restore
profiles passed in phase 9. These are historical CI findings, not target-host
qualification or an SLA.

## Release notes draft
- Bounded cursor pagination and performance measurement harnesses.
- CAS crash-boundary and coordinated backup/restore coverage.
- Non-root container profile and lifecycle checks.
- Optional local Prometheus JVM and HTTP observations.
- Safer operational logs and lifecycle events.
- Linux service deployment example (unqualified).
Known limitations: single coordinator, loopback HTTP, no production parser
activation, no production SLA, and all outstanding gates above.

## Release operator checklist

Preparation committed, execution pending:

- [ ] Select release version and first-party license with the repository owner.
- [ ] Record clean source revision; run full CI and architecture checks once.
- [ ] Resolve runtime dependency inventory, SBOM, notices and security findings.
- [ ] Inspect existing shaded JAR with scripts/inventory-release-artifact.py.
- [ ] Package the approved artifact using scripts/package-release.py; record
  source provenance independently of the supplied commit claim.
- [ ] Verify archive checksum and manifest; inspect all packaged files.
- [ ] Qualify systemd installation, upgrade and rollback on a disposable target.
- [ ] Verify startup/shutdown logs and secret canaries, including third-party logs.
- [ ] Run representative mixed traffic and shutdown/restore drills.
- [ ] Complete soak and performance report against agreed thresholds.
- [ ] Approve remaining risks, sign off and publish the versioned artifact.

Record each gate's date, exact artifact digest, environment, commands, evidence
location, result, reviewer and deviations. Missing evidence means pending,
not passed. No release tag or production approval is created by this checklist.
