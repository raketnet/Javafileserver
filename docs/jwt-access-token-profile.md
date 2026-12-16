# JWT access-token profile

Initial resource server contract: RFC 9068-style signed JWT access tokens,
RS256 only, signed protected typ at+jwt (or application/at+jwt).
Explicit trusted issuer, API-specific audience, canonical UUID tenant_id,
nonblank sub, client_id and jti, required exp and iat, optional nbf.
Scope is a space-delimited string; only exact files:read, files:write and
files:delete grant permissions. No role, wildcard or forwarded-header grants.

The issuer must guarantee access-token type and tenant membership; a generic
OIDC ID token must not pass. Require issuer-specific integration validation.
The verifier must bound compact token length, reject unsupported critical
headers, reject unknown keys, and validate signature before consuming claims.
Limit lifetime to a configurable short duration, enforce bounded skew and
reject expired/future tokens. JWKS endpoint comes only from trusted config,
never token-supplied jku/x5u. No custom signature algorithms.

TokenAuthenticator is the transport-independent inbound authentication port.
The JOSE implementation will be isolated in a separate adapter module.
A static trusted RSA key verifier is the first implementation gate; bounded
HTTPS JWKS refresh and rotation are separate gates, not silently optional
production guarantees. No HTTP protection exists until composition is wired.

References: RFC 9068, RFC 8725, RFC 7519.
