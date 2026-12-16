# Security domain

Phase 7.2 introduces SecurityContext, Permission, AuthorizationPolicy and
SecuredFileService in riddler-service. There are no new library dependencies.

The context is immutable, uses defensive copying, and has a redacted string
representation. It is a trusted internal value: constructing it does not
authenticate a caller. The future authentication adapter must create it only
after successful token validation. No raw bearer tokens are stored in it.

The policy checks both the configured tenant and explicit permission before
delegation. Read covers list, metadata and download; write covers upload;
delete is separate. No wildcard or implicit administrator grant. Missing
context, wrong tenant and missing permissions are denied without touching
storage. FileService remains a trusted internal API.

This step does not secure the existing HTTP routes yet. HTTP authentication,
pre-multipart authorization, provider qualification, trusted configuration
and integration testing are subsequent gates. Do not expose the server to
untrusted clients.

## HTTP boundary (incremental implementation)

SecuredFileController implements the same five routes using RequestSecurity
and SecuredFileService. It checks credentials and permission before multipart
or UUID/query parsing. Authorization is also enforced in the secured service.
Authentication failures map to 401 with Bearer challenge; permission failures
map to 403. Multiple Authorization headers are rejected. The secured controller
is tested separately using real Javalin and a deterministic authenticator.
Production ServerLifecycle still registers the legacy controller: the next
composition step must select secure mode explicitly and bind tenant/config,
then remove implicit unsecured startup. Do not expose the current server.

## Server composition

JWT is the default SECURITY_MODE; missing issuer, audience, JWKS endpoint,
unsupported provider or missing canonical CAS_TENANT_ID rejects startup.
Only cas and cas-s3 are accepted in JWT mode. The same configured tenant
binds the provider and authorization policy. Secure mode registers only
secured file routes and minimal /health/live. Swagger and storage readiness
are intentionally not exposed. Both modes bind IPv4 loopback; a trusted
local TLS reverse proxy is required for external secure deployment.
SECURITY_MODE=development explicitly selects the legacy controller for
trusted local development. No automatic fallback. Existing tests and smoke
script opt in explicitly. JWT cache defaults: 5 min TTL, 10 s refresh interval,
3 s HTTP deadline, 30 s skew, 15 min maximum token lifetime. Startup validates
configuration but does not contact JWKS until needed; failures deny requests.
Actual deployed identity provider and secured storage integration remain gates.
