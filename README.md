# Riddler — Modular Java File Storage

Riddler is a lightweight REST file server and embeddable Java storage engine.
It provides a consistent file API across local, PostgreSQL and S3-compatible
storage, with optional content-addressable storage (CAS), tenant-scoped
deduplication and JWT-based access control.

Built with Java 21, Maven, Javalin and PostgreSQL. No Spring or DI container.

## What Riddler provides

- Upload, list, inspect, download and delete files through a REST API.
- Pluggable storage providers discovered at startup through Java ServiceLoader.
- Immutable binary content, SHA-256 checksums and tenant-scoped deduplication
  with CAS providers.
- Persistent metadata, recovery and asynchronous physical cleanup with CAS.
- JWT authentication, explicit read/write/delete permissions and tenant isolation
  in secured CAS deployments.
- Embeddable Java interfaces independent of HTTP and storage implementations.

Riddler is experimental software, not a production-qualified service.
CAS and CAS-S3 require one active coordinator per namespace; remote object
storage does not imply distributed ownership or high availability.

## Quick start

Requirements: JDK 21, Maven 3.9+, and Docker for the full integration test suite
or PostgreSQL development environment. The commands below use Bash from the
repository root.

```bash
mvn clean verify
JAR=riddler-server/target/riddler-server-3.0.0-SNAPSHOT.jar

SECURITY_MODE=development STORAGE_TYPE=filesystem STORAGE_PATH=./data \
  java -jar "$JAR"
```

The server listens on IPv4 loopback, port 7070 by default. In another terminal:

```bash
curl -f http://127.0.0.1:7070/health/ready
printf 'Hello Riddler\n' > example.txt
curl -i -F "file=@example.txt" http://127.0.0.1:7070/api/v1/files
```

Open [Swagger UI](http://127.0.0.1:7070/swagger) or
[OpenAPI YAML](http://127.0.0.1:7070/openapi.yaml) in development mode.
Swagger loads assets from a CDN. Stop the foreground server with Ctrl+C.

Development mode is deliberately unsecured. Do not expose it through a proxy
or to untrusted clients. JWT mode is the default and requires explicit
security settings and a supported CAS provider.

## Choose a storage provider

| Provider | Metadata | Binary data | Typical use |
|---|---|---|---|
| `filesystem` | Local files | Local files | Simple local development |
| `postgres` | PostgreSQL | PostgreSQL | Database-backed development |
| `composed` | PostgreSQL | Local immutable blobs | Separate metadata and binary storage |
| `cas` | PostgreSQL | Local immutable blobs | Tenant-scoped deduplication |
| `cas-s3` | PostgreSQL | S3-compatible object storage | Remote binary storage with deduplication |

The first three providers support development mode only. Composed and CAS
providers require dedicated database/root pairs, explicit offline initialization,
and stable namespace configuration. Local immutable storage requires filesystem
support for hard links and directory fsync; Linux is the intended environment.

### PostgreSQL development

```bash
docker compose up -d --wait postgres
export DB_URL=jdbc:postgresql://localhost:5432/riddler
export DB_USER=riddler DB_PASSWORD=local-dev-only
SECURITY_MODE=development STORAGE_TYPE=postgres java -jar "$JAR"
```

Compose defaults are for local development. Existing database volumes retain
their credentials. Run the JVM on the host: the optional full Compose profile
does not publish HTTP.

### Local CAS

Create a dedicated empty database and storage root once, with no server
running against them:

```bash
docker compose exec -T postgres createdb -U riddler riddler_cas
export DB_URL=jdbc:postgresql://localhost:5432/riddler_cas
export DB_USER=riddler DB_PASSWORD=local-dev-only
export STORAGE_PATH="$PWD/data-cas"
export CAS_SINGLE_HOST=true
export CAS_TENANT_ID=11111111-1111-4111-8111-111111111111

java -cp "$JAR" dk.dc.riddler.composed.CasStorageProvider initialize
SECURITY_MODE=development STORAGE_TYPE=cas java -jar "$JAR"
```

On subsequent starts, retain the same root, database and tenant UUID and omit
initialization. Uploading identical bytes creates separate logical file IDs
while sharing verified physical content within the tenant.

For [Composed storage](docs/composed-storage.md) and
[CAS-S3 setup](docs/cas-s3-runtime.md), follow their dedicated provisioning
instructions. CAS-S3 requires a dedicated, unversioned bucket/prefix.

## Authenticated server

For an initialized CAS namespace, retain its storage configuration and supply
the trusted issuer, audience and HTTPS JWKS endpoint:

```bash
export SECURITY_MODE=jwt
export JWT_ISSUER=https://identity.example.com
export JWT_AUDIENCE=riddler
export JWT_JWKS_URI=https://identity.example.com/keys
STORAGE_TYPE=cas java -jar "$JAR"
```

Replace the example identity provider settings with real deployment values.
JWT access tokens must satisfy the [access-token profile](docs/jwt-access-token-profile.md),
including RS256, a matching tenant UUID and explicit scopes:
`files:read`, `files:write`, `files:delete`.

The server rejects incomplete security configuration. It binds to 127.0.0.1;
external access requires a trusted local TLS reverse proxy. Secure mode exposes
only authenticated file operations and minimal liveness, not Swagger or storage
readiness. Actual issuer/proxy interoperability and operational security must
be qualified before untrusted exposure. See [security deployment](docs/security-deployment.md).

## REST API

| Method | Path | JWT permission |
|---|---|---|
| GET | /health/live | Public liveness |
| GET | /health/ready | Development only |
| POST | /api/v1/files | files:write |
| GET | /api/v1/files?limit=20&offset=0 | files:read |
| GET | /api/v1/files/{id}/metadata | files:read |
| GET | /api/v1/files/{id} | files:read |
| DELETE | /api/v1/files/{id} | files:delete |
| GET | /api/v1/files/{id}/processing?limit=16&offset=0 | files:read (secured CAS only) |

Example authenticated calls (TOKEN is a valid access token obtained from your
identity provider; keep it secret):

```bash
BASE=http://127.0.0.1:7070
curl -i -H "Authorization: Bearer $TOKEN" -F "file=@example.txt" "$BASE/api/v1/files"
curl -H "Authorization: Bearer $TOKEN" "$BASE/api/v1/files?limit=20&offset=0"
ID=replace-with-returned-uuid
curl -H "Authorization: Bearer $TOKEN" "$BASE/api/v1/files/$ID/metadata"
curl -f -H "Authorization: Bearer $TOKEN" -o downloaded.bin "$BASE/api/v1/files/$ID"
curl -i -H "Authorization: Bearer $TOKEN" -X DELETE "$BASE/api/v1/files/$ID"
```

Upload returns 201, a Location header and file metadata. Deletion returns 204
on success. Invalid credentials return 401, insufficient permissions or wrong
tenant 403, missing authorized file 404, oversized upload 413, rate limiting
429, and admission exhaustion 503. In development mode omit the Bearer header.
See [API reference](docs/api.md).

## Architecture

Riddler separates application services, domain contracts and infrastructure
adapters. The HTTP server is a composition root, not the owner of storage
implementation details.

```mermaid
flowchart TB
    HTTP[HTTP clients] --> API[Javalin REST API]
    API --> AUTH[Authentication and authorization]
    JAVA[Trusted embedded Java callers] --> SERVICE
    AUTH --> SERVICE[File service]
    SERVICE --> CORE[Core storage contracts]
    ROOT[Server startup composition] -.-> SPI[Provider SPI / ServiceLoader]
    SPI -.-> ADAPTERS
    CORE --> ADAPTERS

    subgraph ADAPTERS[Storage adapters]
        FS[Filesystem]
        PG[PostgreSQL]
        COMP[Composed / CAS / CAS-S3]
    end

    FS --> DISK[(Local filesystem)]
    PG --> DB[(PostgreSQL)]
    COMP --> DB
    COMP --> DISK
    COMP --> S3[(S3-compatible storage)]
```

Core defines storage contracts; service owns orchestration; adapters implement
infrastructure. Startup composition selects providers through the SPI.
The JWT implementation is isolated in its own adapter module.
Embedded callers are trusted and must enforce their own authorization boundary;
they retain ownership of upload streams and must close download streams.

### Experimental content processing

Content processing is developed separately from the available server file API.
The following diagram shows the experimental extraction components and their
intended integration boundary. The dashed connections are not enabled server
runtime paths. The operating-system sandbox is a required deployment gate,
not an implemented security guarantee.

```mermaid
flowchart TB
    SERVER[File server / storage service]
    SERVER -. Future integration .-> JOBS[Durable processing jobs]
    JOBS --> PORT[ContentProcessor SPI]
    PORT --> TIKA[IsolatedTikaProcessor]
    TIKA --> SUP[ProcessSupervisor]
    TIKA --> PROTO[RDP1 protocol contracts]
    SUP -->|Bounded stdin / stdout| CHILD

    subgraph CHILD[Separate parser JVM - implemented]
        ENTRY[ParserChildMain] --> MIME[MIME detection]
        MIME --> TXT[Plain text]
        MIME --> PDF[PDF text layer]
        MIME --> ZIP[ZIP expansion and directory guards]
        ZIP --> OOXML[OOXML format and relationship policy]
        OOXML --> WORD[DOCX]
        OOXML --> EXCEL[XLSX]
        OOXML --> SLIDES[PPTX]
        TXT --> BOUND[BoundedText]
        PDF --> BOUND
        WORD --> BOUND
        EXCEL --> BOUND
        SLIDES --> BOUND
    end

    PROTO -. Shared framing and response schema .-> ENTRY
    SANDBOX[Required OS sandbox - not implemented] -. Future containment .-> CHILD
```

The parser runs in a separate JVM and communicates over a bounded binary
protocol. PDFBox and Apache POI are isolated in the parser runtime module.
Extraction is advisory, not malware scanning. The experimental parser is not
registered as an active server processing pipeline. OS-enforced resource limits,
network and filesystem isolation, and descendant cleanup must be qualified
before processing untrusted documents in production.

Build and test the experimental parser independently:

```bash
mvn -pl riddler-parser-runtime -am clean verify
python3 scripts/smoke-test-parser.py
```

See the [architecture guide](docs/architecture.md) and
[content processing design and qualification gates](docs/phase-8-plan.md),
and [experimental Linux isolation requirements](docs/parser-isolation.md).

## Configuration

| Variable | Default / requirement |
|---|---|
| SECURITY_MODE | jwt; development is explicit |
| PORT | 7070 |
| STORAGE_TYPE | filesystem (requires development mode) |
| STORAGE_PATH | ./data |
| MAX_UPLOAD_BYTES | 26214400 (25 MiB) |
| DB_URL | jdbc:postgresql://localhost:5432/riddler |
| DB_USER / DB_PASSWORD | riddler / riddler (Compose password: local-dev-only) |
| JWT_ISSUER / JWT_AUDIENCE / JWT_JWKS_URI | Required in JWT mode |
| CAS_TENANT_ID | Stable UUID required for CAS |
| CAS_SINGLE_HOST | false; must explicitly enable CAS |
| COMPOSED_SINGLE_HOST | false; must explicitly enable composed |
| CAS_S3_SINGLE_HOST | false; must explicitly enable CAS-S3 |

See the storage and security guides for garbage collection, resource budgets,
metrics, S3 settings and remote reconciliation. Use dedicated deployment
credentials instead of the development defaults.

## Operations and documentation

- [Architecture](docs/architecture.md) and [storage contract](docs/storage-contract.md)
- [Composed storage](docs/composed-storage.md), [CAS storage](docs/cas-storage.md),
  [CAS-S3 setup](docs/cas-s3-runtime.md)
- [Security deployment](docs/security-deployment.md) and [API reference](docs/api.md)
- Offline migrations: [legacy](docs/legacy-migration.md),
  [CAS](docs/cas-migration.md), [CAS-S3](docs/cas-s3-migration.md)

Keep coordinated database and binary backups. Never reuse namespace markers,
switch providers against existing data or run multiple active coordinators.
Logical deletion is permanent. CAS-S3 reconciliation retains generation
tombstones. No malware quarantine, distributed fencing or production SLA is
provided. Production extraction and malware scanning are not enabled. Secured CAS exposes read-only experimental processing status.

For development and contribution details, see the [roadmap](docs/roadmap.md).
