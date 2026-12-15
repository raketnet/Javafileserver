# Storage contract

- Upload streams belong to the caller. Download streams must be closed by the caller.
- The configured maximum upload size applies to both adapters; the default is 25 MiB.
- Oversize uploads throw UploadTooLargeException, mapped to HTTP 413.
- Opening a missing file throws StoredFileNotFoundException, mapped to HTTP 404.
- StorageException represents storage failures; other I/O exceptions may still propagate.
- PostgreSQL persists size and checksum; V2 backfills existing V1 records.
- Testcontainers starts disposable PostgreSQL 17 instances for both migration and shared storage contract tests. A supported Docker-compatible runtime is required locally and in CI.
- Every adapter extends StorageContract from riddler-test-support. The suite checks roundtrip, metadata, checksum, upload limits, pagination, missing files and stream ownership.
- Run all tests with `mvn clean verify`. PostgreSQL tests are not silently skipped when Docker is unavailable.
- Filesystem crash consistency and concurrent operation guarantees remain open for phase 3.
