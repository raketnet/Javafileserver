# Phase 5 concurrency review

Publication and retirement share a coordinator monitor. Candidate streaming and
byte comparison execute outside it, with upload permits and physical reader
leases protecting lifetime. The admission monitor is not held while acquiring
the coordinator monitor; drain waits outside the publication monitor.

Direct close previously rejected active readers before stopping admission, and
could stop uploads but still admit readers after rejecting active uploads.
Close now consistently enters draining state before checking either population.
Existing streams and admitted uploads can finish; new readers and uploads are
rejected. Retry close after drain. Metadata operations remain serialized and
are permitted until final close.

Remaining limits: database writes use a global advisory lock; filesystem cleanup
and metadata queries hold the coordinator monitor. Drain timeout does not bound
monitor acquisition or adapter close latency. No formal deadlock proof or
performance speedup claim. Measure lock waits and repeat benchmark on controlled
hardware before additional optimization.
