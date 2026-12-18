# Storage contract

- Upload streams belong to the caller. Download streams must be closed by the caller.
- The configured maximum upload size applies to storage uploads; the default is 25 MiB.
- Oversize uploads throw UploadTooLargeException, mapped to HTTP 413.
- Opening a missing file throws StoredFileNotFoundException, mapped to HTTP 404.
- StorageException represents storage failures; other I/O exceptions may still propagate.
- PostgreSQL persists size and checksum; V2 backfills existing V1 records.
- Testcontainers starts disposable PostgreSQL 17 instances for both migration and shared storage contract tests. A supported Docker-compatible runtime is required locally and in CI.
- Every adapter extends StorageContract from riddler-test-support. The suite checks roundtrip, metadata, checksum, upload limits, pagination, missing files and stream ownership.
- Run all tests with `mvn clean verify`. PostgreSQL tests are not silently skipped when Docker is unavailable.


## Ownership and pagination

The composition root owns storage and closes it only after stopping request
admission and completing active operations. Server storage adapters must
support concurrent requests; this does not imply transactional snapshots,
distributed ownership or crash consistency for every provider. Download
streams may retain resources until closed. CAS retains namespace ownership
when active streams or uploads prevent a successful drain.

Offset pagination retains its existing service behavior: limit is clamped
 to 1–100 and negative offsets to zero. Cursor pagination is optional via
FilePageReader, with a separate tenant-scoped SharedFilePageReader catalog
capability. The service rejects cursor limits outside 1–100; adapter-level
limits may differ. A null cursor starts the first page; ordering is creation
time descending then file ID ascending, excluding the previous position.
Each page contains visible records, not a snapshot of the entire traversal.
