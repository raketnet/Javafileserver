# Offline Composed to CAS migration

Provision a separate CAS database and root first. Stop source and destination
writers. Use a disposable, consistent snapshot of phase 3 PostgreSQL metadata
and its local blobs; opening the source may perform recovery and Flyway changes.
Never migrate the only original. Export the normal CAS settings and:

    export MIGRATION_OFFLINE_SNAPSHOT=true
    export SOURCE_STORAGE_PATH=/path/to/composed-snapshot
    export SOURCE_DB_URL=jdbc:postgresql://localhost:5432/composed_snapshot
    export SOURCE_DB_USER=riddler
    export SOURCE_DB_PASSWORD=local-dev-only
    java -cp riddler-server/target/riddler-server-3.0.0-SNAPSHOT.jar dk.dc.riddler.composed.CasMigrationCommand copy

Optional MIGRATION_PAGE_SIZE defaults to 100. The destination is exclusively
owned without a periodic GC worker; cleanup is explicitly run after copying.
Logical UUID, filename, content type, size, SHA-256 and microsecond timestamp
are preserved. Identical bytes share a physical generation within the target
tenant. Existing records on retry must match metadata and both source and
destination integrity checks. An abandoned, never-published file ID can be
retried using fresh operation and physical identities. Published IDs are
never reused. Restart after a failed migration to recover pending reservations.

Overlapping roots and identical JDBC URLs are rejected. Distinct JDBC URLs can
alias the same database; provision and audit genuinely separate snapshots.
No all-files transaction, no automatic cutover and no source deletion. Verify
complete inventories including records not visible through FileStorage and
retain coordinated backups. CAS remains experimental single-host storage.

Integration coverage exercises two PostgreSQL containers, preserved metadata,
identical content, repeated copy, abandoned reservation recovery and source retention.
