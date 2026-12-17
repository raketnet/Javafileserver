# Experimental Linux parser isolation

## Status

The Java isolation contract exists, but no qualified Linux execution provider
is wired into the server. Do not process untrusted documents in production
using the direct-process constructor. A separate JVM is not a security sandbox.

## Deployment model

A trusted administrator provisions a dedicated systemd system-service profile.
The Riddler account must not receive general sudo, arbitrary transient-unit
creation privileges or permission to change the security profile. The future
launcher must accept only a fixed parser executable and deployment-controlled
arguments, with document bytes transported through RDP1. No document-controlled
command, unit property, environment variable or path is accepted.

The initial immutable profile is represented by SystemdIsolationProfile.
It describes unit-file settings, not D-Bus property values or a verified
runtime policy. Resource defaults are 256 MiB memory, no swap, one CPU worth
of quota, 64 tasks and 30 seconds runtime. These are experimental budgets.

## Required containment

- Non-root, dedicated identity, empty ambient and bounding capabilities.
- Private network and devices, no privilege escalation or namespace creation.
- Read-only system mounts and protected home directories.
- Explicit read allowlist for the JDK, parser artifact and necessary runtime
  files; isolated, size-bounded temporary storage. ProtectSystem alone does
  not restrict reads. PrivateTmp alone does not impose a storage quota.
- Block access to host IPC endpoints, including filesystem Unix sockets.
  PrivateNetwork and AF_UNIX restriction alone do not ensure this.
- Qualify seccomp syscall filtering and JVM compatibility.
- Verify unified cgroups v2, effective memory, swap, CPU and task limits,
  non-root identity, namespaces and mount restrictions on the target host.
- No unrestricted fallback on provisioning, startup or verification failure.
- Whole-cgroup termination and verified cleanup, including descendants after
  the leader exits, on success, failure, timeout and cancellation.

## Qualification

The future transport and service lifecycle must be designed together; a
successful systemd client exit alone does not prove service termination.
Test using a real systemd system manager with the intended privileges.
Negative probes must cover network, host file access, IPC, process creation,
memory exhaustion, timeout, descendant cleanup and unavailable isolation.
Run all parser formats under the effective profile before enabling the
processor. The profile rendering unit tests do not establish OS enforcement.

## Java adapter boundary

The internal LinuxProcessIsolation adapter accepts only an exact fixed workload
and resource policy on Linux. Its VerifiedLauncher contract must establish
and verify the OS sandbox before allowing document processing. The current
adapter does not implement that launcher or attest its behavior; it is not
available for production wiring. The deployment-owned launcher and verified
whole-cgroup cleanup remain mandatory implementation gates.

SystemdProcessSandbox separates unit cleanup from transport cleanup. Its
UnitController must stop and verify the exact execution cgroup independently
of the transport state. A successful controller return is currently trusted;
real systemd verification and bounded controller execution remain open.

CgroupUnitController now checks the cgroup v2 populated flag after a trusted
stop action, within a shared cleanup deadline. Missing status is failure,
including a group removed before verification. A successful empty snapshot
is meaningful only if the stop action guarantees the exact unit identity and
prevents repopulation. The current tests simulate the kernel status file;
real systemd lifecycle and cgroup retention are not yet qualified.

## Initial real-host qualification probe

An administrator-only script, scripts/qualify-parser-linux.py, launches a
fixed Python probe under a transient systemd profile on a disposable Linux
host. It checks effective cgroup v2 resource limits, UID, capabilities,
no-new-privileges, seccomp and selected network/IPC restrictions. A separate
manual Parser Linux qualification workflow runs the probe. This is not a
production launcher, does not yet execute the parser, and is not proof of
read allowlisting, descendant cleanup, timeout or full host IPC isolation.
The production Riddler account must never receive the privileges used by
this CI-only qualification script. The workflow has not yet been verified.

The optional --systemd mode of scripts/smoke-test-parser.py now reuses the
same transient profile for all five parser formats and malformed fixtures.
The administrator stages the standalone JAR in a readable temporary directory
under /var/lib and invokes a fixed Java command; no uploaded bytes influence
unit configuration. This mode is limited to disposable qualification hosts.
The manual workflow builds fixtures first. Effective limits and JVM
compatibility remain unverified until the workflow passes. No production
launcher, complete read allowlist or verified descendant cleanup is provided.

The real-host probe additionally requires a started workload to be terminated
with systemd Result=timeout or Result=oom-kill for runtime and memory tests.
A forked-child probe checks that the original child is no longer live after
leader exit and unit cleanup, using PID plus kernel start time. These bounded
qualification workloads run only on a disposable administrator-controlled host.
They do not attest production launcher identity, all descendant races or full
filesystem/IPC containment. Actual workflow execution remains pending.

## OCI container alternative (selected next implementation path)

The standalone parser has a dedicated Dockerfile, non-root UID and fixed JVM
entrypoint. Build after Maven verify with `podman build -t riddler-parser:qualification riddler-parser-runtime` (or docker build). Run
`python3 scripts/smoke-test-parser.py --container podman` (or docker).
Each fixture uses a fresh named container, immutable local image ID, no network,
read-only root, dropped capabilities, no-new-privileges, bounded tmpfs, memory,
CPU and PID limits. The host test forces container removal even after timeout.
A push-triggered CI workflow exercises Docker on a disposable hosted runner.
The base image tag is not yet digest-pinned; CI is not evidence of rootless
production enforcement. Rootless Podman is the preferred deployment candidate.
No runtime socket mount or production wiring is authorized by this change.
Java lifecycle adapter, effective policy attestation and negative containment
qualification remain required; no unrestricted fallback is acceptable.

## Experimental Java Podman adapter

PodmanProcessIsolation implements the existing isolation port for a fixed local
image ID and parser-default policy. It requires rootless cgroup v2 mode, invokes
a fixed command with no mounts, disables pulling and logging, sets a runtime
timeout, and removes the named container before checking runtime absence.
Unit tests cover fixed arguments and rejection of mutable image references.
Docker qualification #1 passed all five formats. The Java Podman adapter is
not wired into the server and is not qualified: effective resource attestation,
startup/cleanup races, bounded control subprocess I/O and real rootless
lifecycle/descendant verification remain mandatory. Dedicated account and
trusted runtime configuration required. No claim of production isolation.

Rootless Podman CI now builds the parser image, exercises all formats and
runs an opt-in Java ProcessSupervisor integration test twice against the
real runtime. The workflow checks no named parser containers remain.
Control subprocess output is read concurrently with a bounded deadline and
size limit. This improves the control pipe handling but does not yet attest
kernel descendant cleanup or eliminate all startup races. CI pending.

Live Java coverage now includes malformed RDP1 input followed by successful
reuse of the supervisor, and a partial header with open stdin requiring the
runtime to terminate the blocked parser. Cleanup is retried to exercise
idempotence. CI checks for residual named containers even after test failure.
The runtime timeout test checks a nonzero exit within 45 seconds; it does not
independently attest the exact kill reason. Rootless qualification pending.

## Experimental processor registry integration

The Tika module now declares a separate ServiceLoader provider, `tika-podman`.
It accepts only IMAGE_ID (immutable local SHA-256 ID) and WORK_DIRECTORY
(absolute trusted directory). The fixed Podman executable and default policy
cannot be overridden by configuration. All adapters share one process capacity
slot. Validation and opening do not launch a process. The provider is not
packaged in the production server; the existing MIME-only provider is unchanged.
Unit tests cover discovery and configuration. Effective containment, cleanup
failure fencing across adapter instances, and deployment qualification remain
open. Do not activate on untrusted input. CI pending.

Shared parser admission is now permanently fenced in the JVM when an isolated
supervisor reports an unverified launch or cleanup. Releasing a reserved slot
cannot clear the fence. The experimental Podman provider shares one slot across
all worker instances. Restart requires administrator inspection of residual
containers; the fence is not persistent across JVM restarts. Unit tests cover
cross-adapter launch failure and permanent admission fencing. CI pending.

Before each launch, the adapter now rejects any registered residual parser
container in the dedicated local runtime. A live test covers rejection from
a fresh adapter while a previous container exists. This is a conservative
restart guard, not automatic deletion or a durable lock; deployment must
retain exclusive ownership of the runtime account. Concurrent independent
JVMs and unregistered startup remnants are not covered. CI #231 full and
parser builds passed. Container qualification #4 failed on Podman's bare
hex image ID and a separate Maven Central HTTP 429. Normalize strictly
validated image IDs in smoke tests and CI; rerun qualification required.

## Qualification checkpoint

At commit 944e6af, full Maven and parser CI #232 and both container
qualification jobs #5 passed. This establishes functional Docker and rootless
Podman qualification on the CI host, including Java protocol exchange,
malformed input recovery, timeout and registered residual-container rejection.
Production activation remains blocked on effective kernel resource verification,
startup/cleanup race review and target-host deployment validation. No claim
of a complete security boundary. ClamAV qualification is tracked separately.

## Effective policy qualification probe

Both container CI jobs now run a trusted shell probe from the built parser
image with the same resource and privilege flags. It checks kernel cgroup v2
memory, swap, CPU and task limits, effective UID/GID, capability mask,
no-new-privileges, loopback-only interfaces, read-only root mount and the
32 MiB tmpfs mount options. It verifies removal of the probe container.
This is a CI-host configuration check, not per-launch attestation of the
Java adapter, a workload stress test or a proof of descendant termination.
The probe overrides the image entrypoint only for qualification. Results
pending; production activation remains blocked.

At 1e26579, both effective container policy probes (#6) and full/parser builds (#234) passed. This qualifies the tested CI configuration, not every deployment. ClamAV live qualification #1 installed and updated the scanner but timed out during readiness. The next run captures service diagnostics and handles fragmented PONG responses. Root cause remains unconfirmed.

Architecture review: separated bounded CLI transport into package-private
PodmanCommandRunner, leaving workload policy and lifecycle in
PodmanProcessIsolation. Restored eager null validation for the fenced Tika
exchange. Added direct control transport regression tests for output bounds,
nonzero exits and deadlines. No changes to public configuration or activation.
Remaining review items: registration/cleanup races, exclusive runtime ownership,
control subprocess descendant cleanup and target-host qualification.

Lifecycle refactoring: the Java adapter creates the container synchronously,
validates its full ID and registered pre-start state, and only then attaches
and starts the immutable ID. Partial startup failures attempt removal by the
reserved name, including when creation did not return an ID. Cleanup failures
are suppressed on the original failure and the supervisor remains fenced.
Existing real-runtime tests exercise the new sequence. The pre-start check is
identity/state verification, not effective policy attestation. A timed-out
create subprocess and concurrent external owners still require review; the
runtime account must remain exclusive. Qualification pending.

ClamAV qualification #2 reported failure to open/parse the custom config.
Use the distribution-standard /etc/clamav/clamd.conf on the disposable CI
runner, verify readability as the service user, and fail readiness promptly
if the service exits. This addresses a possible path/access policy mismatch;
precise underlying cause and live scanner qualification remain unverified.

## Cooperative runtime ownership

The adapter acquires a nonblocking OS file lock in WORK_DIRECTORY before
runtime inspection or creation, and releases it only after successful
container removal verification. Failed startup retains the lease conservatively;
failed cleanup retains the active sandbox. Operators must use the same private,
local, administrator-controlled directory for every JVM sharing a Podman account.
Never delete/replace the lock file. This is cooperative exclusion, not protection
against arbitrary external Podman commands, differing directories, or JVM/host
crashes; residual inspection and administrator recovery remain necessary.
Unit tests cover contention and release within one JVM; cross-JVM validation
and latest container CI remain pending. Production activation stays disabled.

Runtime lease regression now launches a separate JVM and checks contention,
subsequent acquisition and release. This exercises cooperating processes on
the same local lock file; crash recovery and arbitrary external runtime use
are not established by this test. ClamAV live qualification #3 passed at
6e95a5b. Latest container and cross-JVM qualification remain pending.
