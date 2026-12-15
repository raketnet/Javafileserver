# Composed storage (experimental, opt-in)

A dedicated composition plugin wires PostgreSQL metadata, immutable local blobs,
namespace verification, local ownership and the storage coordinator. Existing
filesystem and postgres providers remain the defaults/alternatives.

Use a dedicated PostgreSQL database and durable local filesystem root, on one
host only. Do not copy the namespace marker to another live root or run legacy
writers against this database. No distributed fencing, HA or automatic failover.
The explicit acknowledgement is a deployment contract, not technical host fencing.

Export STORAGE_PATH, DB_URL, DB_USER, DB_PASSWORD, COMPOSED_SINGLE_HOST=true
and optionally MAX_UPLOAD_BYTES. With the server stopped, provision once:

    java -cp riddler-server/target/riddler-server-3.0.0-SNAPSHOT.jar dk.dc.riddler.composed.ComposedStorageProvider initialize

Then start normally with STORAGE_TYPE=composed and the same environment.

Normal startup never provisions or rebinds identities. It acquires local ownership,
reads the marker, migrates the database schema, verifies identity, recovers staging
and journal operations, and only then returns storage to the server. An interrupted
initialization requires operator review; no automatic deletion or repair. Use
coordinated backups. Offline legacy migration is available; see [migration guide](legacy-migration.md). Not safe for untrusted clients.
