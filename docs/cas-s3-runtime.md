# Experimental CAS-S3 composition

The experimental CasS3StorageProvider is registered as cas-s3 with ServiceLoader.
The SDK client factory stays in riddler-storage-s3; composed depends on the
adapter but imports no AWS SDK types. Existing local CAS profile is unchanged.

Provision an empty dedicated local root, database and pre-created unversioned
bucket/prefix. The local remote-binding marker, S3 marker and database UUID must
all match. Initialization is not an atomic three-resource transaction; inspect
partial provisioning manually, never auto-rebind. Do not copy the local root
to another host. CAS_SINGLE_HOST and CAS_S3_SINGLE_HOST must both be true.
This is cooperative single-host ownership, not distributed fencing. The bucket
must exclude external writers and lifecycle deletion of active objects.

Configuration: STORAGE_PATH, DB_URL/USER/PASSWORD, CAS_TENANT_ID, existing CAS
limits/GC/metrics settings, S3_ENDPOINT, S3_REGION (us-east-1), S3_BUCKET,
S3_PREFIX (trailing slash), S3_ACCESS_KEY, S3_SECRET_KEY, S3_ALLOW_HTTP (false).
Remote sweep defaults: CAS_S3_RECONCILE_INTERVAL_MS=30000,
CAS_S3_RECONCILE_BATCH_SIZE=10. SDK API timeout 30s, attempt timeout 10s.
Shutdown stops both workers before closing coordinator resources.
CI #89 verified ServiceLoader integration, server configuration and packaged
registration. CI #99 verified the subsequent review fixes. No production or
multi-host claim.

Provision offline after creating the dedicated bucket, database and root:
```bash
export CAS_SINGLE_HOST=true CAS_S3_SINGLE_HOST=true
# Set the remaining required variables described above.
java -cp riddler-server/target/riddler-server-3.0.0-SNAPSHOT.jar dk.dc.riddler.composed.CasS3StorageProvider initialize
STORAGE_TYPE=cas-s3 java -jar riddler-server/target/riddler-server-3.0.0-SNAPSHOT.jar
```
Only use trusted development deployments; HTTP API authentication is absent.
The packaged smoke checks provider registration and the default filesystem
profile; remote HTTP end-to-end verification is a separate gate.

Startup and provisioning now require successful GetBucketVersioning and reject
any nonempty versioning status, including Suspended. Credentials must permit
this operation. Operators must prevent later changes to versioning and lifecycle
configuration; startup validation is not continuous policy enforcement.

When stage deletion fails, subsequent uploads fail closed until restart and
exclusive recovery; already admitted uploads may finish. Downloads remain
available subject to backend health. Investigate filesystem errors before restart.
Remote reconciliation exposes riddler.cas.reconciliation.duration,
riddler.cas.reconciliation.attempts (completed/failed) and
riddler.cas.reconciliation.run.failures. A completed attempt does not imply
that a physical object existed or bytes were reclaimed. Both maintenance
workers are stopped before closing shared resources; stop failure retains ownership.
