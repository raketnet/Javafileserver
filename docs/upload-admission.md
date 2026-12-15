# Upload admission

Phase 5.3 introduces a package-private UploadAdmissionController with
fail-fast count and conservative byte reservation limits. Every admitted upload
reserves the maximum configured upload size, independent of declared length.
Permit close is idempotent and releases the reservation exactly once.
Shutdown stops admission and supports interruptible timed drain without holding
the publication monitor. A timeout does not release active permits.

The byte budget bounds potential bytes of admitted operations only; existing
content, retired candidates awaiting cleanup, HTTP multipart staging and other
processes require separate resource controls. CAS runtime now uses permits around reservation, staging and publication.
Default limits are 32 uploads and 32 times the configured maximum file size
(saturating at Long.MAX_VALUE). Configure CAS_MAX_CONCURRENT_UPLOADS and
CAS_UPLOAD_BYTE_BUDGET. Candidate streaming is outside the coordinator monitor;
publication and cleanup remain serialized. Close rejects active uploads, stops
admission and retains ownership; retry after drain. Reader-only close rejection
retains existing behavior. Runtime shutdown now stops the GC worker and calls drainAndClose with a 30-second upload/reader drain budget. New uploads and reader acquisition are rejected during drain; timeout/interruption retains ownership and permits a retry. The budget is not a hard deadline for monitor acquisition or adapter close. Direct close retains its existing fail-fast semantics. Capacity exhaustion maps to HTTP 503 with Retry-After: 1.
Offline import remains serialized. HTTP multipart staging is not covered.
