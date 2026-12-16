# Riddler — Modular Java File Storage

Riddler is a standalone REST file server and embeddable Java storage engine.
It uses Java 21, Maven, Javalin 7.3.0 (Jetty 12), JDBC, HikariCP and Flyway. No Spring or DI container.

**Development status:** phases 1–6 are merged into master. Experimental
content-addressable storage (CAS), tenant-scoped deduplication and periodic garbage
collection are CI-verified. Phase 5 adds bounded parallel CAS uploads, paged recovery and optional local metrics. Phase 6 adds the experimental CAS-S3 profile, remote recovery and offline migration; merged in [PR #5](https://github.com/raketnet/Javafileserver/pull/5), post-merge CI #109 passed. Full regression CI #104 passed; the associated dependency scan reported zero Maven findings. Container and production qualification remain open.
Phase 7 security work is in progress; see [security plan](docs/phase-7-plan.md).
Do not expose any profile to untrusted clients: authentication and authorization
are not implemented.

## Architecture at a glance

```mermaid
flowchart TD
    Client["HTTP client"] --> Server["Javalin controllers"]
    Server --> Service["FileService"]
    Service --> Port["FileStorage — core port"]
    Bootstrap["ServerLifecycle / composition root"] --> Registry["StorageRegistry / ServiceLoader"]
    Registry --> FS["filesystem provider"]
    Registry --> PG["postgres provider"]
    Registry --> CP["composed provider"]
    Registry --> CAS["cas provider"]
    Registry --> S3CAS["cas-s3 provider"]
    S3CAS --> DC
    S3CAS --> RR["RemoteReconciliation"]
    RR --> BP
    RR --> CC["CleanedGenerationCatalog"]
    CC --> DB
    FS -. implements .-> Port
    PG -. implements .-> Port
    CP --> SC["StorageCoordinator"]
    CAS --> DC["DeduplicationCoordinator"]
    CAS --> GC["GarbageCollector"]
    GC --> DC
    SC -. implements .-> Port
    DC -. implements .-> Port
    SC --> MP["TransactionalMetadataRepository"]
    DC --> CR["SharedContentRepository"]
    SC --> BP["BlobStore"]
    DC --> BP
    MP --> DB[("PostgreSQL 17")]
    CR --> DB
    BP --> Disk["Immutable local blobs (local profile)"]
    BP --> S3["S3 immutable blobs (remote profile)"]
    FS --> Disk
    PG --> DB
```

Arrows represent runtime calls and composition, not Maven dependency direction.
Core contracts have no dependency on infrastructure or HTTP. The server discovers
trusted plugins at startup; only the selected provider opens resources.

## Storage profiles

| Profile | Metadata | Binary data | Characteristics |
|---|---|---|---|
| `filesystem` (default) | Local files | Local files | Simple, no database; legacy crash-consistency limitations |
| `postgres` | PostgreSQL | PostgreSQL bytea | Single database; driver buffering on downloads |
| `composed` | PostgreSQL journal | Immutable local blobs | Phase 3, explicit recovery and local ownership |
| `cas` | PostgreSQL shared catalog | Immutable local blobs | Phase 4, deduplication and periodic cleanup; experimental |
| `cas-s3` | PostgreSQL shared catalog | S3-compatible immutable blobs | Phase 6, single-host ownership, remote reconciliation; experimental |

Composed, CAS and CAS-S3 require dedicated local storage roots, separate PostgreSQL
databases, explicit offline provisioning and one active coordinator per namespace.
CAS-S3 uses remote object storage but none of these profiles provides distributed coordinator ownership or HA.

## Maven modules

| Module | Responsibility |
|---|---|
| `riddler-core` | FileStorage, metadata and blob ports, validation, CAS domain contracts |
| `riddler-spi` | StorageProvider, configuration and ServiceLoader registry |
| `riddler-service` | FileService, coordinators, recovery, migration and garbage collection |
| `riddler-storage-filesystem` | Legacy filesystem, immutable blob store, local ownership and markers |
| `riddler-storage-postgres` | Legacy bytea, metadata and CAS repositories, Flyway migrations |
| `riddler-storage-s3` | Immutable S3 blobs, bounded staging, namespace and SDK client factory |
| `riddler-storage-composed` | Composed, CAS and CAS-S3 provider composition, provisioning and migration CLI |
| `riddler-server` | Javalin REST, OpenAPI, Swagger and executable JAR |
| `riddler-test-support` | Reusable storage and blob contract tests |
| `riddler-integration-tests` | Cross-adapter tests with PostgreSQL, filesystem and SeaweedFS |

```mermaid
flowchart LR
    Server["server"] --> SPI["spi"]
    Server --> Service["service"]
    Server -. runtime .-> Adapters["filesystem / postgres / composed"]
    SPI --> Core["core"]
    Service --> Core
    Adapters --> Core
    Adapters --> SPI
    Composed["composed composition module"] --> Service
    Composed --> FS["filesystem"]
    Composed --> PG["postgres"]
    Composed --> S3["s3"]
    S3 --> Core
```

## Quick start (local development)

Requirements: JDK 21, Maven 3.9+, Docker with Compose for PostgreSQL and
Testcontainers integration tests. Composed/CAS require a local filesystem
supporting hard links and directory fsync (Linux is the intended environment).
Commands below use Bash; run from the repository root.

```bash
mvn clean verify
JAR=riddler-server/target/riddler-server-3.0.0-SNAPSHOT.jar
STORAGE_TYPE=filesystem STORAGE_PATH=./data java -jar "$JAR"
```

The default HTTP port is 7070. Open
[Swagger UI](http://localhost:7070/swagger) or
[OpenAPI YAML](http://localhost:7070/openapi.yaml).
Swagger UI loads assets from a CDN.

In a second terminal:

```bash
curl -f http://localhost:7070/health/ready
printf 'Hello Riddler\n' > example.txt
curl -i -F "file=@example.txt" http://localhost:7070/api/v1/files
```

Use the returned Location or UUID for download and deletion. Stop the foreground
server with Ctrl+C. For a build without executing tests use
`mvn -DskipTests package`; this is not a verified build.

### PostgreSQL profile

For a fresh local development database, the Compose defaults below match the
example environment. Existing volumes retain their original credentials.

```bash
docker compose up -d --wait postgres
export DB_URL=jdbc:postgresql://localhost:5432/riddler
export DB_USER=riddler
export DB_PASSWORD=local-dev-only
STORAGE_TYPE=postgres java -jar "$JAR"
```

Alternatively run both database and server in containers:

```bash
docker compose --profile full up --build -d
curl -f http://localhost:7070/health/ready
docker compose --profile full down
```

The full Compose profile runs the legacy PostgreSQL backend. It does not
provision Composed or CAS. Copy `.env.example` to `.env` to customize Compose;
export matching DB_* values for host JVM commands. PowerShell users can use
`$env:STORAGE_TYPE='postgres'` and equivalent assignments before running Java.

### Composed profile (phase 3)

Stop existing servers first. With the local Compose database running, create a
**new dedicated empty database** (once; default development credentials assumed).

```bash
docker compose exec -T postgres createdb -U riddler riddler_composed
export DB_URL=jdbc:postgresql://localhost:5432/riddler_composed
export DB_USER=riddler DB_PASSWORD=local-dev-only
export STORAGE_PATH="$PWD/data-composed"
export COMPOSED_SINGLE_HOST=true
java -cp "$JAR" dk.dc.riddler.composed.ComposedStorageProvider initialize
STORAGE_TYPE=composed java -jar "$JAR"
```

Run initialize only once, offline, with a new empty root. On subsequent starts
use the same settings and omit initialize. See [Composed storage](docs/composed-storage.md).

### CAS profile (phase 4, experimental)

Use a **different dedicated empty database and root**, and retain a stable
tenant UUID. This example uses a fixed development UUID; choose your own for
a new namespace and do not change it on restart.

```bash
docker compose exec -T postgres createdb -U riddler riddler_cas
export DB_URL=jdbc:postgresql://localhost:5432/riddler_cas
export DB_USER=riddler DB_PASSWORD=local-dev-only
export STORAGE_PATH="$PWD/data-cas"
export CAS_SINGLE_HOST=true
export CAS_TENANT_ID=11111111-1111-4111-8111-111111111111
export CAS_GC_INTERVAL_MS=5000 CAS_GC_BATCH_SIZE=100
java -cp "$JAR" dk.dc.riddler.composed.CasStorageProvider initialize
STORAGE_TYPE=cas java -jar "$JAR"
```

Upload the same file twice: the logical UUIDs differ, but the active physical
generation is shared after successful comparison. The unused candidate is
deleted asynchronously. See [CAS profile](docs/cas-storage.md).
Do not reuse a phase 3 database or root. Phase 3-to-CAS migration uses an explicit offline snapshot copy; see [CAS migration](docs/cas-migration.md).

### CAS-S3 profile (phase 6, experimental)

Provision a separate empty database and local root and a dedicated, pre-created
unversioned S3 bucket/prefix. Configure the S3 endpoint and credentials and set
both CAS_SINGLE_HOST and CAS_S3_SINGLE_HOST to true. Use HTTPS except in
explicit local development. See [runtime setup](docs/cas-s3-runtime.md)
and [offline migration](docs/cas-s3-migration.md).

```bash
# With all required database, tenant and S3 variables already configured:
java -cp "$JAR" dk.dc.riddler.composed.CasS3StorageProvider initialize
STORAGE_TYPE=cas-s3 java -jar "$JAR"
```

Never share the namespace between hosts. See [remote recovery](docs/s3-remote-recovery.md)
and [performance results](docs/phase-6-performance-results.md).

## HTTP API

| Method | Endpoint | Purpose |
|---|---|---|
| GET | /health/live | Liveness |
| GET | /health/ready | Storage readiness |
| POST | /api/v1/files | Multipart upload (field: file) |
| GET | /api/v1/files?limit=20&offset=0 | Paginated metadata |
| GET | /api/v1/files/{id}/metadata | File metadata |
| GET | /api/v1/files/{id} | Download |
| DELETE | /api/v1/files/{id} | Delete logical file |

```bash
BASE=http://localhost:7070
curl -i -F "file=@example.txt" "$BASE/api/v1/files"
curl "$BASE/api/v1/files?limit=20&offset=0"
ID=replace-with-returned-uuid
curl "$BASE/api/v1/files/$ID/metadata"
curl -f -o downloaded.bin "$BASE/api/v1/files/$ID"
curl -i -X DELETE "$BASE/api/v1/files/$ID"
```

Upload returns 201 Created, a Location header and FileRecord containing UUID,
size and SHA-256. Oversized files return 413. CAS admission rejection returns 503. Downloads are attachments.
See [API reference](docs/api.md).

## CAS upload and reference lifecycle

```mermaid
sequenceDiagram
    participant C as Client
    participant A as FileService
    participant D as DeduplicationCoordinator
    participant R as SharedContentRepository
    participant B as BlobStore
    C->>A: Upload stream
    A->>D: save
    D->>R: Reserve candidate and file identities
    D->>B: Write immutable candidate and compute SHA-256
    D->>R: Find tenant content key
    alt No active generation
        D->>R: Atomically publish new generation and reference
    else Matching key
        D->>B: Compare candidate and active bytes
        D->>R: Atomically attach verified reference
        Note over R: Retire unused candidate
    end
    D-->>A: FileRecord
    A-->>C: 201 Created
```

```mermaid
stateDiagram-v2
    [*] --> CANDIDATE
    CANDIDATE --> ACTIVE: Publish new
    CANDIDATE --> RETIRED: Duplicate or abandon
    ACTIVE --> RETIRED: Last logical reference removed
    RETIRED --> CLEANED: Readers drained and physical absence confirmed
```

CAS uses a tenant-scoped key (tenant UUID, SHA-256, byte length) and independent
physical generation UUIDs. Full byte comparison precedes reuse. Reference rows
are authoritative; physical cleanup is durable and never targets a reused UUID.
Reader leases protect streams across logical deletions. Startup recovers pending
operations only after exclusive ownership and namespace verification.

## Configuration reference

| Variable | Default | Description |
|---|---|---|
| PORT | 7070 | HTTP listener port |
| STORAGE_TYPE | filesystem | filesystem / postgres / composed / cas / cas-s3 |
| STORAGE_PATH | ./data | Local storage directory |
| MAX_UPLOAD_BYTES | 26214400 | Maximum upload bytes (25 MiB) |
| DB_URL | jdbc:postgresql://localhost:5432/riddler | JDBC URL |
| DB_USER | riddler | Database user |
| DB_PASSWORD | riddler | JVM default; Compose default is local-dev-only |
| COMPOSED_SINGLE_HOST | false | Explicit composed deployment acknowledgement |
| CAS_SINGLE_HOST | false | Explicit CAS deployment acknowledgement |
| CAS_TENANT_ID | required for CAS | Stable trusted tenant UUID |
| CAS_GC_INTERVAL_MS | 5000 | Fixed delay between GC runs |
| CAS_GC_BATCH_SIZE | 100 | Maximum cleanup entries inspected per run (1–10000) |
| CAS_MAX_CONCURRENT_UPLOADS | 32 | Maximum admitted concurrent uploads |
| CAS_UPLOAD_BYTE_BUDGET | 32 × MAX_UPLOAD_BYTES (saturated at Long.MAX_VALUE) | Worst-case admitted candidate capacity, not disk quota |
| CAS_METRICS_PORT | 0 | Optional IPv4 loopback Prometheus listener, disabled by default |
| CAS_S3_SINGLE_HOST | false | Explicit remote single-host acknowledgement |
| CAS_S3_RECONCILE_INTERVAL_MS | 30000 | Remote sweep fixed delay |
| CAS_S3_RECONCILE_BATCH_SIZE | 10 | Remote sweep batch size (1–10000) |
| S3_ENDPOINT | required for CAS-S3 | Trusted S3 endpoint |
| S3_REGION | us-east-1 | Signing region |
| S3_BUCKET, S3_PREFIX | required for CAS-S3 | Dedicated bucket and prefix ending in slash |
| S3_ACCESS_KEY, S3_SECRET_KEY | required for CAS-S3 | Trusted credentials |
| S3_ALLOW_HTTP | false | Explicit development-only HTTP opt-in |

Development credentials are not production secrets. Embedded callers retain
ownership of upload streams and must close download streams.

## Testing and quality

```bash
mvn clean verify
mvn -pl riddler-core,riddler-service -am test
mvn -pl riddler-integration-tests -am verify
bash scripts/smoke-test.sh
```

The full test suite uses JUnit, reusable contract tests, ArchUnit, PostgreSQL 17
via Testcontainers, real filesystem integration, HTTP tests, concurrency and
fault injection. CI also checks the executable JAR. Docker must be available
for the full suite. See the [CI workflow](.github/workflows/maven.yml).

## Migration, backup and limitations

- Legacy filesystem/PostgreSQL to Composed: explicit offline snapshot copy;
  see [migration guide](docs/legacy-migration.md). No destructive automatic migration.
- Composed to CAS: explicit offline snapshot copy; see [CAS migration](docs/cas-migration.md). Never switch profiles against existing data.
- Local CAS to CAS-S3: explicit [offline snapshot migration](docs/cas-s3-migration.md).
- CAS-S3 retains CLEANED tombstones for recurring late-write reconciliation; sweep cost grows with history. No automatic compaction.
- Use coordinated backups of database and binary root. Do not copy namespace
  markers into another live root or run legacy writers on a dedicated namespace.
- Composed/CAS use cooperative single-host ownership, not distributed fencing.
  Power-loss qualification and real network-partition testing remain outstanding.
- CAS streams candidates and compares content concurrently; metadata operations and publication remain serialized, with a global catalog mutation lock,
  and uses bounded keyset pages for periodic cleanup (startup recovery also uses bounded pages; total recovery time is unbounded).
- CAS tenant scoping is not authentication/authorization. No TLS configuration,
  rate limiting, malware scanning or production SLA is provided by this project.
- Legacy bytea downloads buffer data and may hold DB connections; filesystem
  listings scan metadata. Logical deletion is permanent.
- Ambiguous successful uploads can return errors to clients; no exactly-once API.
- Never use `docker compose down -v` unless you intend to destroy the database volume.

## Further documentation

- [Architecture and design decisions](docs/architecture.md)
- [Storage contract](docs/storage-contract.md) and [lifecycle](docs/lifecycle.md)
- [Phase 3 metadata/blob ADR](docs/adr/0002-metadata-blob-separation.md)
- [CAS ADR](docs/adr/0003-content-addressable-storage.md), [core contracts](docs/cas-contracts.md),
  [catalog](docs/cas-postgres-catalog.md), [repository](docs/cas-repository.md),
  [coordinator](docs/cas-coordinator.md) and [runtime](docs/cas-storage.md)
- [Remote storage ADR](docs/adr/0005-s3-blob-storage.md), [phase 6 review](docs/phase-6-review.md), [dependency review](docs/dependency-review.md)
- [Roadmap](docs/roadmap.md) and [phase 3 review](docs/phase-3-review.md)
