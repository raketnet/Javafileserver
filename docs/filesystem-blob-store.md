# Filesystem BlobStore

The standalone adapter stores UUID-addressed immutable binary content in a dedicated,
trusted local root. Uploads stream into a staging file with SHA-256 and size computed
in one pass. The file is forced before an atomic, no-replace hard-link publication.
The directory is forced after publication and deletion. An exception after publication
has an uncertain outcome; the coordinator must reconcile by identity.

Requires a filesystem supporting same-directory hard links and directory fsync
(e.g. suitable Linux local filesystems). Unsupported platforms fail rather than
silently weaken durability. Provision the root on durable storage before deployment;
creation of its parent directory hierarchy is not a power-loss durability guarantee.
No external process may modify the root. The adapter does not provide reader leases
or enforce exclusive coordinator ownership. Staging recovery must be invoked only
after exclusive ownership is established and before accepting traffic.

find re-hashes the content to obtain an integrity descriptor; normal metadata reads
should use MetadataRepository. No per-blob metadata sidecar is required. Existing
FilesystemStorage remains unchanged. This adapter is not yet a runtime provider.

Shared BlobStoreContract checks immutable identity, checksums, empty content, bounded
uploads, interrupted streams and caller ownership. Adapter-specific tests check
reopen, staging recovery and concurrent publication. These are not power-loss tests.
