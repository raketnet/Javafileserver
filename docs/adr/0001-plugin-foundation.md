# ADR 0001: Startup-discovered storage plugins

Status: Accepted design; incremental implementation.

Use Java ServiceLoader for startup discovery of trusted, deployment-installed providers.
Provider identifiers must be unique and stable. Providers are stateless factories and
allocate resources only when opened. The composition root owns the selected storage
instance and closes it on shutdown. Configuration is immutable and must not be logged.
No runtime hot loading, untrusted plugin sandbox, or dependency between plugins.

The SPI initially wraps the existing FileStorage contract. Splitting metadata and blobs
is a separate migration with explicit consistency and recovery semantics.
The executable assembly must merge META-INF/services entries when shading plugins.

Tests: JUnit registry tests, shared storage contracts, Testcontainers for external
services, real HTTP integration tests, ArchUnit for dependency rules. Testcontainers replaces the CI-only PostgreSQL service and runs the migration test in a disposable database.
