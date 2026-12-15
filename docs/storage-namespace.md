# Storage namespace binding

V4 adds a singleton metadata namespace UUID. A dedicated blob root holds the same
UUID in a durable, immutable marker. Explicit provisioning requires an empty
metadata table and an empty blob directory (apart from the stable ownership lock).
Normal startup must read and compare both identities before staging cleanup,
journal recovery or serving requests. Missing, invalid or mismatched identities
are fatal; never silently create or repair a binding during startup.

Provisioning is not a cross-store transaction. An interruption between marker and
database creation leaves a partial binding that requires explicit operator review;
do not automatically rebind or erase either side. Provision only offline under
exclusive ownership with no other database writers. These are building blocks,
not yet a wired runtime provisioning command.

The marker prevents accidental pairing of independently provisioned roots and
metadata schemas. It is not host fencing: copying a marker or restoring a cloned
root can duplicate identity. The first deployment profile must restrict ownership
to a single host and one dedicated root; remote failover is not supported.
Use coordinated backups and preserve namespace identity; never reuse it for a
different storage pair.
