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
