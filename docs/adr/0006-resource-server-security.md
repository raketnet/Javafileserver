# ADR 0006 — Resource server identity and authorization

Status: implemented for experimental single-tenant HTTP resource server; CI #127 passed. Final dependency rescan and merge review pending; not production qualification.

## Context

The HTTP API currently exposes all file operations without identity checks.
FileService is transport independent. CAS tenant ID comes from trusted
configuration, not from caller identity. Legacy filesystem, postgres and
composed profiles do not enforce a tenant boundary. UUIDs are identifiers,
not credentials. All file records in a configured CAS tenant are shared.

## Decision

Use an external OAuth 2.0/OIDC authorization server issuing signed JWT
access tokens for this API. Riddler is a resource server, not a login service.
Never accept ID tokens as a substitute for access tokens; document the issuer's
access token profile and enforce configured issuer, API-specific audience,
algorithm allowlist, signature and required time claims, subject and tenant.
Validate token purpose according to the agreed issuer profile, not an
unverified JWT header. No arbitrary issuer/JWKS URLs from requests or tokens.
Use a maintained JOSE library after dependency and license review; no custom
cryptographic implementation. Bound token sizes, clock skew and key-fetch
timeouts; reject unknown keys and invalid signatures. Explicitly test
rotation and unavailable issuer behavior.

Authentication yields immutable verified identity and a limited permission
set. Define transport-independent authorization policy and secured file use
cases outside HTTP controllers. Core storage ports and adapters must not
import JWT, OIDC or HTTP types. The unsecured FileService is a trusted internal
API, not an enforcement boundary for arbitrary embedded callers. Every public
HTTP file route must use the secured use cases; enforce this through route
coverage and architecture tests. Unknown permissions do not grant access.

Initial permissions:
- files:read — list, metadata, download
- files:write — upload
- files:delete — delete

Require explicit grants, no implicit admin or wildcard permission. Authenticate
and authorize before multipart parsing and before any data access. Missing or
invalid credentials return 401 with appropriate Bearer challenge; a valid
identity lacking permission or with an incompatible tenant returns 403.
Authorized missing records return 404. Do not reveal file existence across
tenant boundaries. Avoid logging tokens, credentials or sensitive claims.

## Tenant model

Initial secure scope is one trusted configured tenant per server process.
Verify a signed tenant claim against the configured CAS_TENANT_ID before
every file operation; never derive storage roots or database URLs from user
input. Reject non-CAS providers in secure mode until their tenant model is
qualified. No per-user ownership or ACL semantics: permissions apply to all
files of the configured tenant. Do not claim multi-tenant routing.

## Deployment and failure behavior

Secure mode must fail startup on incomplete or invalid security configuration.
Unauthenticated development mode must be an explicit opt-in, not an accidental
fallback. Review startup defaults, local examples and smoke tests together.
Liveness may remain public and minimal; readiness, documentation and metrics
require explicit exposure policy. TLS termination and trusted proxy behavior
must be documented and verified before external use. No reliance on forwarded
identity or tenant headers. Fail closed if verification cannot be performed.
Document short token lifetimes and limits of offline JWT revocation.

## Verification

Unit tests for policy and JWT validation; real HTTP tests for all file
routes, rejected tokens, wrong audience/issuer/tenant, insufficient grants,
expired/future tokens, invalid signature, algorithm confusion, key rotation
and unavailable key sources. Verify rejected calls never touch storage or
parse multipart data. Preserve existing storage contracts and API success
semantics. Add architecture checks, dependency inventory and vulnerability scan.
Production release remains gated on separate operational and storage qualification.
