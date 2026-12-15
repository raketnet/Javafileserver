# Experimental CAS-S3 composition

The candidate CasS3StorageProvider is not yet registered with ServiceLoader.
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
Pending recovery/CI, end-to-end provider tests, config forwarding and packaged
registration remain gates. No production or multi-host claim.
