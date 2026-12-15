# Transactional CAS repository

PostgresSharedContentRepository implements the separate shared-content port on V5.
All mutations use one database-wide transaction advisory lock for this repository
and READ COMMITTED isolation. This deliberately conservative ordering serializes
catalog updates across connections and tenants, but never spans streaming I/O.
Reads use single statements. An error may mean an unknown commit outcome; receipts
and pending reservations are the reconciliation source.

Publication, attachment and retirement update reference rows and journal state
atomically. Cleanup acknowledgements retain tombstones and reject unknown,
wrong-tenant, active or candidate identities. A stale attachment returns Retry.
The coordinator must compare bytes and pin the exact generation before attachment.
Direct SQL writers are unsupported. The advisory lock is not physical ownership
or distributed fencing. Runtime integration, actual physical cleanup, concurrency
stress and fault injection remain future steps. The permanent receipts/tombstones
and global transaction lock are correctness-first choices to revisit with evidence.
