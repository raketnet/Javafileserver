# Offline local CAS to CAS-S3 migration

Copy a disposable, consistent offline snapshot of the local CAS database and
blob directory into a separately provisioned CAS-S3 namespace. Preserve the
tenant UUID, logical file IDs, names, content types, timestamps, sizes and
SHA-256. Physical generation identities may change. Duplicate content is
verified and attached through the normal CAS engine.

Stop writers; provision the target with CasS3StorageProvider initialize.
Use separate roots and PostgreSQL databases; different JDBC URL strings
alone do not prove separate databases. Never use an alias for the same
database. Source startup may recover pending operations or staging entries;
never point at the sole original copy. Target must be dedicated to this
migration, with no external writers or unrelated files.

Set target variables from cas-s3-runtime.md plus:
- MIGRATION_OFFLINE_SNAPSHOT=true
- SOURCE_STORAGE_PATH
- SOURCE_DB_URL, SOURCE_DB_USER, SOURCE_DB_PASSWORD
- MIGRATION_PAGE_SIZE (default 100, range 1–1000)

```bash
java -cp riddler-server/target/riddler-server-3.0.0-SNAPSHOT.jar dk.dc.riddler.composed.CasS3MigrationCommand copy
```

Retry with the same stable snapshot and target. Existing destination records
must match metadata and actual bytes; conflicting records fail the copy.
No source deletion or automatic cutover. Count is verified source records,
not proof of absence of extra destination records. Independently compare
complete inventories before cutover. Offline copy does not run reconciliation
scheduler; normal CAS-S3 startup resumes recurring CLEANED sweeps.
The target must remain offline until verification completes.
