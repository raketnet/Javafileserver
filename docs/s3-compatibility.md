# S3 compatibility spike

Candidate AWS SDK v2 2.31.78 and SeaweedFS image chrislusf/seaweedfs:4.57.
These are explicit evaluation versions, not production recommendations.
AWS SDK and SeaweedFS use Apache 2.0 licensing; transitive dependency,
image digest, vulnerability and maintenance review remain release gates.

The new reactor module depends on core and AWS SDK only; no server or
composed module dependency yet. Testcontainers starts a disposable single
SeaweedFS instance with S3 exposed on a random mapped port. Test credentials
are not production authentication. CI exercises 20 simultaneous two-writer
races using conditional PUT and checks the winning bytes, then attempts
overwrite again. A failure blocks the adapter compatibility gate; do not
replace conditional writes with HEAD then unconditional PUT.

Run: mvn -pl riddler-storage-s3 -am test

No runtime provider or remote recovery implementation yet. Version-tag
pinning is not digest pinning. Compatibility remains unverified until CI.

References:
https://central.sonatype.com/artifact/software.amazon.awssdk/s3/2.31.78
https://github.com/seaweedfs/seaweedfs/wiki/S3-Conditional-Operations

## Checksum qualification

The compatibility test now sends a correct SHA-256 and verifies the returned
bytes, then sends a deliberately wrong SHA-256 with a fresh conditional PUT.
The latter must receive HTTP 400 and must leave no visible object (GET 404).
This is a release gate, not an already verified capability. If the pinned
backend fails it, investigate protocol behavior and either implement verified
readback before publication or reject that backend. Do not remove the test
merely to obtain green CI. Benchmark runs started before this qualification
must be labelled as such if integrity behavior changes.
