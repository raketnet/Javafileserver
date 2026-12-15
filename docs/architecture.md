# Architecture and design decisions

## Design goals

1. Java 21 without Spring or dependency injection frameworks.
2. Core storage API can be embedded in another Maven reactor.
3. HTTP boundary is separate from storage adapters.
4. UUID-based addressing prevents filename/path-based lookup attacks.
5. Flyway owns PostgreSQL schema changes.

## Components

```mermaid
classDiagram
  class FileStorage {
    <<interface>>
    +save(name, type, input) FileRecord
    +find(id) Optional~FileRecord~
    +list(limit, offset) List~FileRecord~
    +open(id) InputStream
    +delete(id) boolean
  }
  FileStorage <|.. FilesystemStorage
  FileStorage <|.. PostgresStorage
  Application --> StorageRegistry
  StorageRegistry --> StorageProvider
  StorageProvider <|.. FilesystemStorageProvider
  StorageProvider <|.. PostgresStorageProvider
  FilesystemStorageProvider --> FilesystemStorage
  PostgresStorageProvider --> PostgresStorage
  Application --> ServerConfig
  Application --> ServerLifecycle
  ServerLifecycle --> FileController
  ServerLifecycle --> HealthController
  ServerLifecycle --> OpenApiController
  ServerLifecycle --> ExceptionMapper
  FileController --> FileService
  HealthController --> FileService
  FileService --> FileStorage
  FileService --> UploadRequest
  FileService --> DownloadHandle
```

## PostgreSQL data model

```mermaid
erDiagram
  FILES {
    uuid id PK
    text name
    text content_type
    bytea data
    bigint size_bytes
    varchar checksum
    timestamptz created_at
  }
```

## Trade-offs

- JDBC keeps persistence transparent and removes ORM complexity.
- Filesystem storage uses bounded-memory copy and a temporary file before publication.
- PostgreSQL `bytea` is convenient but not a true streaming large-file backend; downloads are buffered.
- SHA-256 and size are persisted on insert; Flyway V2 backfills existing rows. Metadata reads do not hash file data.
- Both adapters enforce the shared core UploadPolicy; callers retain ownership of upload streams and must close download streams.
- A production deployment should define identity, authorization and upload scanning policies.

## Plugin discovery

The server discovers trusted providers through Java ServiceLoader. Storage adapters are runtime dependencies; their service descriptors are merged into the executable JAR by Maven Shade. Only the selected provider opens resources. Built-in configuration keys remain unchanged. Third-party configuration namespaces and extension loading are future work.

## Application service

FileService contains transport-independent use cases and depends only on core. It enforces upload limits even for third-party providers, normalizes pagination and exposes a closeable download handle. Upload streams remain caller-owned; the HTTP transport takes ownership of the download stream on successful handoff. The composition root owns storage lifecycle. Metadata and stream acquisition remain separate calls; composed and CAS enforce journal-based publication and reader protection.

## HTTP composition and lifecycle

Application reads configuration, discovers providers and starts ServerLifecycle. Controllers register transport-specific routes and delegate use cases to FileService. ServerLifecycle owns the Javalin instance and storage, stops HTTP before closing storage, and attempts cleanup on startup failure. The HTTP routes and deployment environment keys remain unchanged.

## Automated architecture and HTTP tests

ArchUnit checks dependency boundaries and package cycles. HTTP integration tests use the real Javalin server and discover built-in providers; the filesystem provider runs in an isolated temporary directory. Programmatic server configuration supports port 0 for test isolation; environment configuration still requires a fixed valid port. CI reports Docker diagnostics. Testcontainers 1.21.4 addresses Docker API compatibility. CI also exercises the packaged executable JAR, checks packaged provider descriptors and performs a filesystem upload/download/delete roundtrip.

## Composed and CAS extensions

See the [README](../README.md) for runtime and module diagrams, profile setup,
and API examples. Phase 3 uses a transactional metadata journal and immutable
BlobStore. Phase 4 adds a separate shared content catalog, tenant-scoped keys,
physical reader leases and a lifecycle-managed collector. Both providers use
explicit local ownership and persistent namespace binding. See the phase 3 and
CAS ADRs for invariants, and [CAS runtime](cas-storage.md) for current limits.
