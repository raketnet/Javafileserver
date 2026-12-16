# Phase 7 — Final security review

## Evidence

Baseline master 9ac3559. Reviewed implementation at ecdf7e8, CI #127
(run 49803546397) passed Maven verify and packaged smoke. All 15 ArchUnit
rules passed. Local HTTPS/JWKS tests and signed JWT with actual PostgreSQL/CAS
passed. Dependency scan #5 reported zero Maven findings; SeaweedFS reported
33 findings including seven HIGH. Final rescan requested via workflow change.

## Architecture and invariants

- Core and storage adapters remain independent of HTTP and JOSE. The service
  owns immutable security context, explicit permissions and fixed tenant policy.
  Nimbus is isolated in the JWT adapter, used by server lifecycle composition.
- Secure startup is default and rejects incomplete settings and non-CAS
  providers. Development is explicit and loopback-only; no anonymous fallback.
- RSA verification requires RS256, trusted issuer/key, API audience, signed
  access-token type, mandatory time and identity claims, canonical tenant UUID.
  Key URLs and embedded keys/certificate chains are rejected. Bounded HTTPS
  key retrieval, cache and refresh protect against unbounded key lookup.
- All five file routes check authentication and tenant/permission before
  parsing request data. The secured service repeats authorization. This is
  one configured tenant per process, not multi-tenant routing or file ACLs.
- Fixed admission/rate limits and redacted diagnostic logging reduce exposure;
  they do not guarantee availability or complete compliance audit.

## Remaining qualification

Actual identity provider interoperability and deployment-specific trust,
reverse proxy TLS/connection/body limits and logging, end-to-end secure CAS-S3
HTTP, durable audit, load and fairness tuning, generic error log flood
protection, storage restore and remote partition qualification, container
security and distributed ownership remain open. No untrusted production
exposure is approved. Local TLS tests are not external issuer certification.
The aggregate Maven SBOM scan is report-only and does not prove security.

## Exit decision

Candidate for phase 7 merge as experimental functionality once final scan
and latest CI are reviewed and merge explicitly approved. No production
approval or change to phase 6 ownership limitations.

## Merge evidence

PR #6 merged as c19dacb. Post-merge CI #130 passed. Final pre-merge
CI #128 passed; dependency review #6 reported zero Maven findings and
33 SeaweedFS findings (7 HIGH, 12 MEDIUM, 12 LOW, 2 UNKNOWN).
Experimental functionality only; remaining qualification above unchanged.
