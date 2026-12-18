# Deployment and operations

Riddler is experimental. This guide describes qualified development and CI
profiles, not a production installation approval. Use Java 21 and Maven 3.9+
and dedicated credentials and storage namespaces.

## Build and local operation

From the repository root:

```bash
mvn -B -ntp clean verify
JAR=riddler-server/target/riddler-server-3.0.0-SNAPSHOT.jar
SECURITY_MODE=development STORAGE_TYPE=filesystem STORAGE_PATH=./data java -jar "$JAR"
```

In another terminal, check liveness and development readiness:

```bash
curl -f http://127.0.0.1:7070/health/live
curl -f http://127.0.0.1:7070/health/ready
```

Stop the foreground JVM with Ctrl+C. Development mode is unsecured and must
not be exposed to untrusted clients. For PostgreSQL use the local Compose
database as described in the README. For CAS or CAS-S3 follow the dedicated
provisioning guides; do not initialize an existing namespace again.

## Linux container development profile

The image runs as UID/GID 10001, uses an exec-form Java entrypoint, and
listens on container loopback. Example disposable filesystem profile:

```bash
docker build -t riddler:local .
docker volume create riddler-dev-data
docker run -d --name riddler-dev --read-only --cap-drop=ALL \
  --security-opt=no-new-privileges \
  --tmpfs /tmp:rw,noexec,nosuid,nodev,size=128m,mode=1777 \
  --mount source=riddler-dev-data,target=/data \
  -e SECURITY_MODE=development -e STORAGE_TYPE=filesystem riddler:local
docker logs riddler-dev
docker stop --time 60 riddler-dev
docker rm riddler-dev
```

Use a new volume for this example and verify ownership before startup; an
existing volume may not have the required permissions. Do not publish HTTP
ports. The host cannot directly access a bridged container's loopback listener.
Use the host-local JVM for interactive HTTP development. The optional full
Compose profile is development-only and deliberately publishes no HTTP.
Do not use host networking to bypass this boundary.

## Secured deployment prerequisites

See [security deployment](security-deployment.md), [CAS storage](cas-storage.md)
and [CAS-S3 runtime](cas-s3-runtime.md). JWT requires a canonical tenant UUID,
trusted issuer/audience and HTTPS JWKS. Keep exactly one active coordinator per
namespace. Use a dedicated database and root; CAS-S3 additionally requires a
dedicated unversioned bucket/prefix. Keep credentials outside version control.
No direct public HTTP, development endpoints or metrics exposure is allowed.
A trusted same-host TLS proxy design and actual issuer must be separately
qualified. Secure mode exposes minimal liveness, not development readiness.
Liveness does not establish storage availability.

## Monitoring

CAS/CAS-S3 optionally expose local Prometheus metrics when
`CAS_METRICS_PORT=9091` is configured. Scrape only from the same network
namespace:

```bash
curl -f http://127.0.0.1:9091/metrics
```

The registry and listener are runtime-owned. HTTP metrics use bounded route
and status categories; handler completion is not proof of response delivery.
Storage metrics measure different boundaries. Monitor trends in admission
rejections, failures, upload reservations, cleanup and reconciliation attempts,
JVM memory, GC, threads and processor usage. Cleanup attempts are not backlog
or reclaimed bytes. No production alert thresholds or authenticated remote
metrics export have been qualified. See [CAS metrics](cas-metrics.md).

## Shutdown, backups and recovery

Stop incoming work before terminating the JVM. HTTP shutdown precedes storage
closure. CAS closes its diagnostic listener and GC binder, stops workers,
drains storage and closes metrics. Worker or storage drain can fail; inspect
shutdown logs and verify process termination and ownership release before
restarting. Do not assume a fixed container stop timeout covers every sequential
drain path; qualify the complete shutdown budget under target-host load.

For coordinated offline backup, stop all writers, preserve database and binary
data together, and retain namespace configuration. Restore into an isolated
environment and verify metadata, checksums, references, downloads and deletion
isolation before use. Do not copy a live root, edit catalog tables manually or
start a second coordinator against the same namespace. See [phase 9 plan](phase-9-plan.md)
for local and remote restore evidence. CI timing is not a production RTO/RPO.

## Qualification evidence and release gates

- HTTP metrics regression and shutdown test: [Maven CI](https://github.com/raketnet/Javafileserver/actions/runs/50228931330).
- Three local CAS restart cycles with real PostgreSQL, metrics listener reuse,
  persisted content and GC worker termination: [Maven CI](https://github.com/raketnet/Javafileserver/actions/runs/50230765020).
- SLF4J alignment and isolated parser logging: [Maven CI](https://github.com/raketnet/Javafileserver/actions/runs/50233217657).
- Container lifecycle and filesystem/CAS/CAS-S3 REST smoke tests passed on
  the packaging revision; full Maven/artifact verification remains a separate gate.

Before external production exposure, qualify the actual Linux/RHEL host,
filesystem semantics, image provenance and dependency/license inventory,
TLS proxy and issuer, credentials, connection and request limits, log disclosure
and retention, shutdown under representative load, independent backup/restore,
capacity and alerting. Parser and malware scanning activation remains explicitly
out of scope. No HA, distributed fencing, production SLA or target-host
certification is implied by CI success.
