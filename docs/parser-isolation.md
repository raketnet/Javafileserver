# Parser isolation

## Scope and status

Rootless Podman is the selected Linux deployment candidate for isolated document
extraction. Docker is used as an additional qualification runtime. The parser
is experimental and is not packaged into the default production server. Do not enable
untrusted document extraction using the direct-process constructor: a separate
JVM is not a security sandbox.

## Architecture

```mermaid
flowchart TD
    R[ProcessorRegistry] --> P[PodmanTikaProcessorProvider]
    P --> T[IsolatedTikaProcessor]
    T --> S[ProcessSupervisor]
    S --> I[ProcessIsolation]
    I --> O[PodmanProcessIsolation]
    O --> L[RuntimeLease]
    O --> C[PodmanCommandRunner]
    C --> B[Rootless parser container]
    S <-->|RDP1 stdin/stdout| B
```

The provider is discovered through ServiceLoader as `tika-podman`, accepts
only IMAGE_ID (full sha256-prefixed local image ID) and WORK_DIRECTORY
(canonical absolute directory owned by the service account, mode 0700), and shares one admission slot across workers.
The existing MIME-only provider is unchanged. The parser image contains
the standalone Java 21 parser with Tika, PDFBox and POI. TXT, PDF, DOCX,
XLSX and PPTX are supported. RDP1 is a bounded binary frame carrying document
bytes and a strict UTF-8 JSON response. No document influences CLI arguments.

## Lifecycle and failure handling

1. Verify the canonical private WORK_DIRECTORY and its owner/mode (0700),
   then acquire the cooperative OS file lock (regular file, owner-only 0600).
2. Require Linux, rootless Podman and cgroups v2; reject registered residual
   parser containers.
3. Create a named container with the fixed profile and immutable image ID.
4. Verify the full container ID and registered pre-start state.
5. Start and attach to that ID; exchange bounded RDP1 frames.
6. Stop the attach transport, remove the container and verify its absence.
7. Release the lease only after verified cleanup.

Unverified startup or cleanup fences the supervisor and shared parser admission.
Failed startup retains the lease conservatively; failed cleanup retains the
sandbox. No unrestricted fallback exists. The lock coordinates cooperating
JVMs using the same private local directory. Never delete or replace its
lock file. It does not prevent arbitrary external Podman commands or
different directories from bypassing coordination.

## Fixed security profile

| Control | Setting |
| --- | --- |
| Identity | UID/GID 10001, rootless runtime |
| Network | none |
| Root filesystem | read-only |
| Capabilities | drop ALL |
| Privilege escalation | no-new-privileges |
| Memory | 256 MiB |
| Swap | disabled |
| CPU | one CPU quota |
| Tasks | 64 |
| Runtime timeout | 30 seconds |
| Temporary storage | 32 MiB tmpfs, noexec/nosuid/nodev |
| Host mounts | none explicitly requested |
| Image pulls and container logging | disabled |

The control transport bounds response size and deadlines. The supervisor
has its own execution deadline and bounded pipe I/O. Input staging is outside
that deadline and depends on the caller's stream behavior.

## Build and qualification

On a disposable Linux host with Java 21, Maven and the chosen runtime:

```sh
mvn -B -pl riddler-parser-runtime -am clean verify
podman build -t riddler-parser:qualification riddler-parser-runtime
bash scripts/qualify-parser-container.sh podman
python3 scripts/smoke-test-parser.py --container podman
image="$(podman image inspect --format '{{.Id}}' riddler-parser:qualification)"
export RIDDLER_PODMAN_IMAGE="sha256:${image#sha256:}"
mvn -B -pl riddler-processing-process -am clean verify
```

Docker can be substituted for the image build, policy probe and smoke test.
The Java live adapter tests require rootless Podman. CI covers five formats,
malformed inputs, repeated execution, timeout, residual container checks,
effective kernel resource and privilege settings, and runtime lease contention.
The effective policy probe overrides the entrypoint only for qualification;
it is not per-launch attestation.

## Verified checkpoints and remaining gates

- Full Maven/parser CI #234 and Docker/rootless Podman effective policy
  qualification #6 passed at 1e26579.
- Live ClamAV qualification #3 passed at 6e95a5b.
- Full Maven/parser CI #241 passed at 8aa8ee2, including the cross-JVM lease regression.
- Private directory and lock file validation require fresh CI; live container qualification is pending for these changes.

Before production activation, qualify the exact target host and image, pin
the base image digest, validate dedicated account/runtime configuration and
private local WORK_DIRECTORY, attest effective containment, and verify
startup/cleanup races, control subprocess and workload descendants, crash
recovery, filesystem/IPC exposure and syscall filtering. A container shares
the host kernel and is not proof of complete containment. Do not grant the
Riddler process a privileged container socket or general sudo.

## Operator recovery

If the runtime is fenced, stop the worker service and inspect the dedicated
account's runtime for remaining parser containers and workload processes.
Remove only confirmed orphaned resources after verifying no other service
owns them. Do not delete the lock file or blindly restart. Restart only after
the administrator confirms cleanup and restores the approved environment.
The in-JVM fence does not persist across restart; registered residual checks
cannot detect every unregistered startup remnant.

## Alternate systemd experiment

The systemd profile, LinuxProcessIsolation, SystemdProcessSandbox,
CgroupUnitController and scripts/qualify-parser-linux.py remain experimental
reference implementations, not production launchers. Their unit tests and
manual qualification workflow do not establish complete OS containment.
The systemd path is not the selected deployment route. The administrator-only
qualification script must never be exposed to the production service account.

The private directory checks reject symbolic aliases and group/other access.
They assume trusted, non-replaceable ancestor directories and a dedicated
service account; they are not protection against a malicious account owner.

## Explicit experimental server distribution

Build the regular server without any processing providers:

```sh
mvn -B -pl riddler-server -am clean package -DskipTests
python3 scripts/verify-processing-distribution.py riddler-server/target/riddler-server-3.0.0-SNAPSHOT.jar
```

Build a separate qualification distribution with the experimental providers:

```sh
mvn -B -Pexperimental-processing -pl riddler-server -am clean package -DskipTests
python3 scripts/verify-processing-distribution.py --experimental riddler-server/target/riddler-server-3.0.0-SNAPSHOT.jar
```

The Maven profile only changes packaging, not runtime activation. Processing
still requires explicit plugin configuration and a compatible storage provider.
PDFBox, POI and parser runtime classes must remain outside the shaded server.
This distribution is for controlled qualification, not production approval.
