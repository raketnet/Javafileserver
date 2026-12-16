# Phase 7 — Security and authorization

Baseline master 9ac3559, PR #5 merged, CI #109 passed.
Java 21, Javalin 7, no Spring. This phase secures the HTTP resource server;
it does not implement an identity provider or distributed storage tenancy.

| Step | Scope | Acceptance gate |
|---|---|---|
| 7.1 | Threat model, ADR, trust boundaries | Explicit tenant and identity semantics; no implicit public data routes |
| 7.2 | Security context, permissions and transport-independent authorization | Immutable verified identity; deny by default; tests without HTTP or JWT |
| 7.3 | OIDC-compatible JWT access-token verification adapter | Signature, issuer, audience, expiry, algorithm and trusted key verification; bounded JWKS refresh; negative tests |
| 7.4 | Secured HTTP composition and use cases | Authenticate before body processing; authorize every file operation; consistent 401/403; no anonymous bypass |
| 7.5 | Tenant isolation | Bind verified tenant to configured storage namespace; reject wrong tenant before any storage calls; reject unqualified providers |
| 7.6 | Operational safeguards | Explicit dev-only unsecured mode; safe defaults; request limits; proxy/TLS trust, logging and audit design |
| 7.7 | Security regression and dependency qualification | Real HTTP tests, hostile tokens, route coverage, cross-tenant negatives, concurrency, SBOM/scan; document residual risks |
| 7.8 | Final architecture review and merge | Full CI, packaged smoke, documented deployment contract and explicit merge approval |

Initial secured deployment is one configured tenant per server using CAS or
CAS-S3. Files within that tenant are shared according to granted permissions,
not owned by individual subjects. Multi-tenant routing, per-file ACLs,
revocation beyond token lifetime, browser login, refresh tokens and identity
provider hosting are deferred. Legacy providers remain trusted development
only until tenant isolation is designed and verified for them.

No security certification is implied. Existing CAS-S3 single-host and container
qualification limits remain. See [ADR 0006](adr/0006-resource-server-security.md).

## Exit status

Steps 7.1–7.7 implemented within experimental scope. CI #127 passed full
regression including local TLS/JWKS, signed JWT/CAS, authorization rejection,
HTTP error disclosure and 15 architecture rules. Final dependency rescan and
branch review remain pending. See [final review](phase-7-review.md).
