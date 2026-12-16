# Phase 6 — S3-compatible blob storage

Baseline master 2c917ce (PR #4 merged; post-merge CI #76 passed).
Scope: experimental single-coordinator CAS with remote object storage,
not multi-writer HA. Existing profiles and defaults remain unchanged.

| Step | Scope | Gate |
|---|---|---|
| 6.1 | ADR, compatibility and ownership design | Explicit safety invariants |
| 6.2 | AWS SDK v2 dependency and SeaweedFS Testcontainers spike | Pin version/image, license and dependency review; conditional-write race test |
| 6.3 | S3 BlobStore adapter | Bounded streaming/staging, atomic create-only, exact SHA-256, failure mapping |
| 6.4 | Shared contract and remote fault tests | Duplicate write race, dropped responses, missing versus unavailable, stream close |
| 6.5 | Namespace binding and remote operation recovery | No unsafe ownership handoff or late-write orphan assumption |
| 6.6 | Opt-in CAS composition | Preserve coordinator semantics; reject unsafe configuration |
| 6.7 | Migration, operational docs and benchmarks | Verify offline copy, resource bounds, remote latency |
| 6.8 | Final review and merge | Full CI, packaged smoke, explicit merge approval |

Evaluate SeaweedFS with real S3 protocol calls using Testcontainers, not
mock-only tests. A passing emulator test is not certification of every
S3-compatible backend. No backend version selected before compatibility
and license review. No automatic migration or distributed fencing claim.

See [ADR 0005](adr/0005-s3-blob-storage.md).

## Exit status (PR #5)

Implementation steps 6.1–6.7 are complete within experimental scope. CI #104
passed full regression and executable JAR smoke after HTTP stack migration.
The 72-scenario benchmark ran separately before dependency hardening.
Maven scan #4 reports zero findings; container scan reports 33. Step 6.8
awaits final branch CI, review and explicit merge approval. Dropped-response
and actual network partition qualification, coordinated restore, sustained
sweep cost and remote packaged HTTP end-to-end testing remain production gates.
See [review](phase-6-review.md) and [PR #5](https://github.com/raketnet/Javafileserver/pull/5).
