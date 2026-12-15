# Storage coordinator

StorageCoordinator implements the existing FileStorage compatibility port and depends
only on the new core ports. Startup abandons pending uploads and retries cleanup;
published metadata is never removed by upload recovery. Upload reserves identities
before writing content. Publication is atomic within metadata. Compensation uses a
conditional abandon transition, never a blind blob delete. A failed publication
response may still represent a committed file.

Delete hides metadata before removing bytes. Open streams hold in-process reader
leases; the last successful close may trigger cleanup. Failed cleanup remains durable
and retryable. Shutdown refuses to close adapters while readers remain.

This first implementation serializes coordinator operations, including uploads,
to simplify state transitions. Download reads occur outside the monitor. It is not
a throughput-optimized implementation. External exclusive ownership must be held
through startup, operation and shutdown; no runtime provider is registered yet.
The filesystem staging cleanup is also a responsibility of the exclusive startup
sequence. Recovery and failure-injection tests are required before runtime activation.
