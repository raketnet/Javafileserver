# Shared content core contracts

The core.cas package is additive and independent of phase 3 repository semantics.
TenantId is a UUID supplied by trusted configuration until authorization exists.
ContentKey is tenant + lowercase SHA-256 + length; BlobReference identifies
a physical generation. CandidateUpload reserves independent operation, logical
file and physical candidate identities. SharedFileMetadata validates tenant and
descriptor consistency. BlobCleanup addresses a physical generation.

SharedContentRepository defines atomic reserve, publish-new, attach-verified,
detach and cleanup transitions. A changed winning generation yields Retry without
consuming the reservation. The coordinator is responsible for actual byte equality,
reader pins and exclusive ownership. A publication receipt must survive logical
deletion so an ambiguous response is distinguishable from an abandoned upload.
The persistence design must retain identity tombstones or equivalent durable
non-reuse guarantees, including after cleanup. Receipt retention and compaction
are future design work; no unbounded retention claim is made for production.

Tenant scoping is an internal invariant, not an authorization implementation.
No provider or schema changes in this step.

V7 allows a never-published abandoned file ID to be reserved again with fresh
operation and physical IDs for offline migration. Published file IDs remain
permanently reserved, even after deletion. Operation and physical IDs are never reused.
