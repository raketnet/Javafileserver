# Security deployment (phase 7, experimental)

CI #118 verified the composed startup implementation. JWT is the default.
Configure SECURITY_MODE=jwt, STORAGE_TYPE=cas or cas-s3, canonical
CAS_TENANT_ID, JWT_ISSUER, JWT_AUDIENCE and JWT_JWKS_URI. Missing or invalid
configuration must reject startup. Use the existing explicit CAS namespace
provisioning procedure before starting the server. JWT key resolution is lazy;
an unreachable provider does not grant anonymous access.

Both modes bind 127.0.0.1. External secure access requires an explicitly
configured trusted same-host TLS reverse proxy, no public direct HTTP, no
forwarded identity headers and no authorization-header logging. Secure mode
exposes minimal liveness and authenticated file operations, not readiness
or Swagger. Development mode is deliberately unsecured and must never be
proxied to untrusted clients. Local processes remain trusted.

Docker Compose is a development database setup; PostgreSQL publishing is
loopback-only. A loopback-bound HTTP listener inside a bridged container
cannot be reached via ordinary published ports. The optional full profile
does not publish HTTP pending a deliberate container network design. Run
the executable JVM on the host for local HTTP development.

Security qualification remains incomplete: real issuer TLS/JWKS and
signed-token CAS integration, proxy behavior, audit and DoS safeguards,
container deployment and dependency review are subsequent gates.

## Signed-token integration gate

CI #119 passed all 15 architecture rules and dependency scan #5 reported
zero Maven findings. SeaweedFS remains unqualified: 33 findings including
seven HIGH, twelve MEDIUM, twelve LOW and two UNKNOWN.
SignedCasHttpTest exercises actual PostgreSQL/CAS storage through the real
server lifecycle with signed RSA tokens, a deterministic trusted key resolver
and fixed clock. It covers wrong-tenant, invalid signature, missing credentials,
read-only mutation denial, valid upload/read/delete and disabled diagnostic
routes. The package-local composition seam does not change public startup or
accept request-controlled keys. CI pending. This does not qualify real HTTPS
JWKS transport, issuer interoperability, or CAS-S3 HTTP deployment.

## Authorization decision telemetry

RequestSecurity records exactly one fixed-enum permission/outcome decision
per attempted protected handler authorization via SecurityAudit. The default
SLF4J logger is riddler.security.audit. No tokens, subjects, tenant IDs,
file IDs, filenames, URLs, request headers or exception contents are logged
by this component. GRANTED means permission granted, not successful storage
operation. Logging failures cannot grant access or change a decision.
This is diagnostic security telemetry, not a durable compliance audit trail;
actor attribution, retention, integrity, rate limiting and log-flood protection
remain operational gates. Proxy and generic exception logging need separate
review. HTTP regression asserts outcome counts; CI pending.
