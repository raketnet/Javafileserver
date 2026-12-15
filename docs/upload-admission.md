# Upload admission

Phase 5.3 introduces a package-private UploadAdmissionController with
fail-fast count and conservative byte reservation limits. Every admitted upload
reserves the maximum configured upload size, independent of declared length.
Permit close is idempotent and releases the reservation exactly once.
Shutdown stops admission and supports interruptible timed drain without holding
the publication monitor. A timeout does not release active permits.

The byte budget bounds potential bytes of admitted operations only; existing
content, retired candidates awaiting cleanup, HTTP multipart staging and other
processes require separate resource controls. This component is not yet wired
into runtime. Phase 5.4 will integrate it with lifecycle, candidate staging
and explicit capacity error mapping. No concurrency behavior changes yet.
