# Phase 4 PostgreSQL content catalog

V5 adds independent CAS tables. Existing phase 3 metadata and runtime providers
are unchanged. The schema is not wired to a runtime provider.

- riddler_cas_blob holds physical generations and retained identity tombstones.
  RETIRED rows are durable cleanup obligations; CLEANED rows reserve old IDs.
- riddler_cas_active indexes tenant/checksum/length, with a foreign key requiring
  the exact ACTIVE generation and descriptor.
- riddler_cas_operation reserves operation/file/candidate identities and retains
  publication receipts even after the logical file disappears.
- riddler_cas_reference is the authoritative set of visible logical files.
  Composite foreign keys enforce tenant scope, matching receipt, and active
  generation. A catalog entry cannot be removed while references exist.

Constraints reject several invalid end states, but do not implement the complete
state machine. The repository must atomically reserve candidates, create or
attach a generation, publish receipts and references, abandon candidates,
detach/retire, and acknowledge cleanup. It must prevent arbitrary reactivation,
descriptor modification and receipt deletion. No direct SQL writers are supported.

Initially serialize mutations using a database transaction lock; keep all byte I/O
outside that transaction. Physical reader pins and exclusive local ownership are
coordinator responsibilities. Permanent tombstones and receipts are a correctness
baseline, not a production retention strategy. Compaction requires a separately
reviewed protocol.

Schema tests exercise unique tenant addresses, shared references blocking
retirement, new physical generations, and cross-tenant foreign keys on real
PostgreSQL 17. Repository transaction and crash recovery tests follow.
