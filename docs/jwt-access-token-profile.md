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
The JOSE implementation is isolated in riddler-security-jwt. The static
verification key supports deterministic integration testing; production startup
uses bounded HTTPS JWKS resolution. JWT mode is the server default.

References: RFC 9068, RFC 8725, RFC 7519.

## Static-key implementation

The riddler-security-jwt module uses Nimbus JOSE + JWT 10.11.1 (Apache-2.0,
https://central.sonatype.com/artifact/com.nimbusds/nimbus-jose-jwt/10.11.1).
The first adapter accepts one trusted RSA public key (minimum 2048 bits)
and exact key ID; maximum compact token length 16384 characters, clock skew
0–120 seconds, maximum lifetime up to one hour. Unknown scopes grant nothing.
The static-key constructor itself makes no network calls. Dynamic resolution
and HTTP integration are described below. Dependency scan #5 reported zero
Maven findings; CI #127 passed full regression.

## Key resolution

RsaKeyResolver separates trusted key lookup from JWT verification. The static
constructor remains available. CachedJwksResolver accepts a trusted source,
serializes refresh, caps JSON length at 65536 characters and key count at 64,
rejects duplicate IDs, filters public RSA signing/verification keys, and
throttles unknown-key refresh. Cache TTL is at most 15 minutes; refresh interval
is at least one second. A failed refresh never permits use of expired keys;
previously cached unexpired known keys remain usable until expiry. The source
enforces transport deadlines and response byte limits through HttpsJwksSource.
CI #127 verified cache and HTTP regression.

## HTTPS source

HttpsJwksSource accepts only a configured HTTPS URI with host, no userinfo
or fragment. JDK HttpClient uses normal TLS certificate and hostname checks,
never follows redirects, and enforces a 100 ms–10 s configured deadline
including body receipt via timed asynchronous completion. A streaming body
subscriber cancels responses exceeding 65536 bytes. Only HTTP 200 and valid
UTF-8 proceed to JWKS parsing. Endpoint remains trusted deployment config;
network egress restrictions are an operational requirement. Unit tests cover
endpoint validation and body limits; CI #127 also passed local real TLS,
slow-response and rotation integration tests. CI #114 failed test compilation
because of ambiguous Permission imports; the explicit imports fix that issue.

## Additional review hardening

The accepted RSA profile is deliberately restricted to 2048–4096 bits and
public exponent 65537, for static and cached keys alike. Embedded certificate
chains are rejected alongside token-provided key URLs and embedded JWKs.
Missing required claims and untrusted key URL rejection have explicit tests.
This narrower key profile is a deployment compatibility decision, not an
assertion that every other RSA key is insecure. CI #127 passed.
