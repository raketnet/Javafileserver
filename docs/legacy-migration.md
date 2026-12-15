# Offline legacy migration (API)

LegacyMigration.copy(source, target, pageSize) copies visible legacy records into a
provisioned StorageCoordinator. Stop all source writers and use a stable, preferably
read-only snapshot. Keep the destination exclusively owned and offline. The API
does not call source save/delete/close. Caller owns both stores. Existing legacy
provider constructors may perform startup cleanup or schema migration; open a copy,
not the only original. The offline CLI below uses those same legacy providers; use a disposable snapshot.

The import preserves logical UUID, name, content type, size and SHA-256, with creation
time truncated to PostgreSQL microsecond precision. Physical blob IDs are new.
Size and checksum must match before publishing. Failed operations follow the
existing journal recovery protocol. Retrying from the first page is safe: matching
destination metadata and re-hashed blob are accepted; mismatches stop migration.
Already copied files are revalidated against both source and destination bytes on retry.
The source must remain frozen. No all-files transaction; successfully copied files remain
on failure. The reported count includes already verified destination records.

Only records exposed by the legacy FileStorage API are copied. Orphaned binary
files, invalid metadata and missing records require a separate inventory audit
before cutover. Compare source and target inventories and checksums, preserve a
backup, and never delete source data as part of this procedure.

## Offline command

Provision the composed target first (see composed-storage.md). Export its normal
configuration including COMPOSED_SINGLE_HOST=true. Stop all writers on both
sides. Use an isolated disposable source snapshot, never the only original.
Set MIGRATION_OFFLINE_SNAPSHOT=true and SOURCE_STORAGE_TYPE=filesystem with
SOURCE_STORAGE_PATH, or SOURCE_STORAGE_TYPE=postgres with SOURCE_DB_URL,
SOURCE_DB_USER and SOURCE_DB_PASSWORD. Set MIGRATION_PAGE_SIZE optionally
(default 100). Run:

    java -cp riddler-server/target/riddler-server-3.0.0-SNAPSHOT.jar dk.dc.riddler.composed.LegacyMigrationCommand copy

The command rejects overlapping canonical filesystem paths and identical JDBC
URLs. Distinct JDBC URLs can still alias the same database: the operator must
ensure the source is a separate snapshot. Legacy constructors may mutate that
snapshot through startup cleanup or Flyway. No credentials are passed as CLI
arguments. Failures exit nonzero; rerun with the same frozen source after
investigation. The filesystem command path has integration coverage; PostgreSQL
source copying still requires end-to-end verification.
