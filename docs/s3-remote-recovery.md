# Remote recovery and namespace design

CI #81 passed the shared BlobStore contract, concurrent writes and SDK fault tests.
The remote marker binds a dedicated prefix to a UUID; provisioning refuses any
existing objects and uses conditional creation. Normal startup only reads/verifies.
The marker is not a lock or credential. Provisioning must exclude external writers;
LIST plus conditional marker creation does not atomically fence other object keys.
Database binding and deployment ownership checks remain to be integrated.

## Late writes

A timed-out PUT can complete after the client observes absence and deletes the
candidate. Existing CLEANED catalog rows retain physical UUIDs permanently.
Proposed recovery: add a bounded, recurring keyset scan of CLEANED generations
for the remote profile, issuing idempotent DELETE for each exact retired UUID.
Never reattach CLEANED generations. Scan repeatedly, including after restart,
so late arrivals are eventually removed assuming requests eventually finish and
the backend becomes available. Do not mark an arbitrary listed object safe to
delete based on age, missing references, or a stale listing. Do not compact
tombstones without a proven remote completion fence. This costs remote calls
and needs a documented budget and progress metrics.

Before activation, test delayed PUT completion after cleanup acknowledgement,
restart and scan cursor wrap, transient deletion failure, and preservation of
ACTIVE/CANDIDATE generations. The existing single-coordinator ownership model
must still hold; this reconciler does not provide multi-host fencing.
No runtime integration until these gates pass.

## Verification additions

The recurring sweep now has a dedicated read-only CleanedGenerationCatalog
port and PostgreSQL partial index (V8). Its cursor wraps, skips failed deletes
until the next rotation, and restarts from the beginning after process restart.
Tests cover foreign tenants, active and pending objects, and ownership loss.
The S3 integration test provisions actual PostgreSQL and SeaweedFS containers,
models a late successful PUT after acknowledged cleanup, recreates all client
resources, and checks that the orphan is removed while live/pending objects
remain. This is deterministic event ordering, not a real network-partition test.
Runtime activation remains gated on CI and explicit ownership/configuration.
