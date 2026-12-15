# PostgreSQL transactional metadata adapter

V3 creates an additive riddler_metadata table, separate from legacy files. Logical
and physical identities are unique while reserved, published or awaiting cleanup.
One row is the journal and metadata state; transitions use conditional SQL UPDATE
RETURNING, and cleanup acknowledgement locks and deletes the row transactionally.
Only PUBLISHED rows are visible in find/list.

The adapter uses the existing Flyway migration history. No legacy data is moved.
Timestamp precision is PostgreSQL microseconds. The coordinator must use fresh IDs
and must enforce exclusive ownership, reader leases and physical deletion before
acknowledging cleanup. The adapter alone does not provide those guarantees.
Testcontainers verifies restart persistence, collision rejection, publication,
abandonment and idempotent cleanup. The adapter is not yet a runtime provider.
