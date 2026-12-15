# Experimental CAS runtime profile

Use a dedicated empty PostgreSQL database and dedicated local filesystem root.
Set STORAGE_TYPE=cas, CAS_SINGLE_HOST=true, CAS_TENANT_ID=<UUID>, STORAGE_PATH,
DB_URL, DB_USER and DB_PASSWORD. MAX_UPLOAD_BYTES applies as usual.
CAS_GC_INTERVAL_MS defaults to 5000 and CAS_GC_BATCH_SIZE to 100.

Explicit offline provisioning:
    java -cp riddler-server/target/riddler-server-3.0.0-SNAPSHOT.jar dk.dc.riddler.composed.CasStorageProvider initialize

Normal startup verifies the separate CAS root marker and database binding,
including tenant, before staging or journal recovery. The provider owns a
single coordinator and starts periodic GC only after recovery. Shutdown stops GC
before closing storage. Partial provisioning is fail-closed and requires manual
inspection; do not remove markers blindly. The composed and CAS profiles must
not share a root or database. Legacy direct storage writers and cloned markers
are unsupported. This is not a security boundary or distributed fencing.

No automatic data migration. See [offline phase 3 copy](cas-migration.md).
HTTP integration coverage includes provisioning, duplicate uploads, periodic cleanup, restart and deletion. Do not expose to untrusted clients.
