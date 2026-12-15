# Storage contract

- Upload streams belong to the caller. Download streams must be closed by the caller.
- The configured maximum upload size applies to both adapters; the default is 25 MiB.
- Oversize uploads throw UploadTooLargeException, mapped to HTTP 413.
- Opening a missing file throws StoredFileNotFoundException, mapped to HTTP 404.
- StorageException represents storage failures; other I/O exceptions may still propagate.
- PostgreSQL persists size and checksum; V2 backfills existing V1 records.
- CI starts PostgreSQL 17 and exercises migration, upload, download, metadata and deletion.
- Local database integration tests are opt-in through RIDDLER_TEST_DB_URL, RIDDLER_TEST_DB_USER and RIDDLER_TEST_DB_PASSWORD. Use a fresh disposable database: the test deliberately migrates from V1 to V2.
- Filesystem crash consistency and concurrent operation guarantees remain open for phase 3.
