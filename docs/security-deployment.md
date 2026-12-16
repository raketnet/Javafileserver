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

Security qualification remains incomplete: real issuer TLS/JWKS, proxy behavior, durable audit and DoS qualification,
container deployment and remaining dependency review are subsequent gates.

## Signed-token integration gate

CI #119 passed all 15 architecture rules and dependency scan #5 reported
zero Maven findings. SeaweedFS remains unqualified: 33 findings including
seven HIGH, twelve MEDIUM, twelve LOW and two UNKNOWN.
SignedCasHttpTest exercises actual PostgreSQL/CAS storage through the real
server lifecycle with signed RSA tokens, a deterministic trusted key resolver
and fixed clock. It covers wrong-tenant, invalid signature, missing credentials,
read-only mutation denial, valid upload/read/delete and disabled diagnostic
routes. The package-local composition seam does not change public startup or
accept request-controlled keys. CI #121 passed. This does not qualify real HTTPS
JWKS transport, issuer interoperability, or CAS-S3 HTTP deployment.

## Authorization decision telemetry

RequestSecurity records exactly one fixed-enum permission/outcome decision
per attempted protected handler authorization via SecurityAudit. The default
SLF4J logger is riddler.security.audit. No tokens, subjects, tenant IDs,
file IDs, filenames, URLs, request headers or exception contents are logged
by this component. GRANTED means permission granted, not successful storage
operation. Logging failures cannot grant access or change a decision.
This is diagnostic security telemetry, not a durable compliance audit trail;
actor attribution, retention and integrity remain operational gates. Diagnostic
log rate limits are described below. Proxy and generic exception logging need separate
review. HTTP regression asserts outcome counts; CI #121 passed.

## Authentication admission

RequestSecurity owns one fail-fast admission gate per secured controller
(instance per server). At most 16 token verification operations may run at
once, including JWKS lookup and cache lock wait. Excess work receives HTTP
503 with Retry-After: 1 and a fixed OVERLOADED audit outcome. Permits are
released on success and failure. Malformed credentials are rejected before
admission. This is a fixed initial limit, not a measured tuning recommendation.
It is not a request-rate limit, connection limit, full request concurrency
limit or DoS guarantee. Reverse proxy limits, log-flood protection and
load qualification remain required. CI #122 passed.

## Protected request rate and diagnostic log limits

One constant-memory token bucket per secured controller admits 100 protected
handler attempts per second with burst 200, before credentials or multipart
parsing. All clients share the bucket, including malformed credentials. HTTP
429 and Retry-After: 1 indicate exhaustion. Authentication concurrency remains
separately bounded at 16. These fixed initial values are not performance claims.
No per-client fairness is provided; a single client may exhaust shared capacity.
No untrusted forwarded headers or unbounded client identity map is used.
The limit does not cover unmatched routes, liveness, connection handling or
body reception before the handler; enforce proxy-level limits separately.

Default diagnostic logging emits at most four individual decisions per
permission/outcome combination per one-second window, plus a suppression
summary on the next event after rollover. Suppressed counts saturate at long
maximum; no periodic flush, durable delivery or full audit trail is promised.
Custom audit sinks retain their existing contract. Rate-limited requests use
RATE_LIMITED. Unit and HTTP regression tests are included; CI #123 passed.

## HTTP error disclosure

HTTP exception mapping returns fixed messages for invalid input and generic
HTTP exceptions, preserving status codes. Unexpected failures log a fixed
message without exception text or stack trace at the request boundary.
This deliberately trades diagnostic detail for reduced disclosure of input,
credentials and backend details. Other component logs, proxy logging, generic
error log flooding and production incident diagnostics remain review items.
Regression tests cover attacker-controlled exception messages and 500 responses.
CI #127 passed.

## Real local TLS/JWKS qualification

HttpsJwksIntegrationTest provisions an ephemeral self-signed localhost certificate
using JDK keytool, creates a dedicated trust store, and serves JWKS over the JDK
HTTPS server. It verifies successful trusted TLS, rejection of untrusted certificates
and hostname mismatch, rotation over HTTPS, redirect refusal, oversized response
cancellation, stalled response timeout and failure after cache expiry. A package-local
SSLContext constructor supports test trust without changing public startup or
JVM-wide trust settings. Production continues to use normal JVM TLS trust.
CI #127 passed; this local protocol test does not qualify a deployed identity provider,
reverse proxy, or full production security posture.
