# Linux service installation (candidate)

These files are untested deployment templates, intended for a dedicated
Linux/RHEL host with Java 21 and an already built trusted shaded server JAR.
They do not build software. The service runs only on loopback; configure a
qualified local TLS proxy separately. Never proxy development mode.

## Install
As administrator, create a dedicated system account/group riddler, with no
interactive login. Create /opt/riddler/releases/<version> owned by root,
 /etc/riddler owned by root, and /var/lib/riddler/data owned by riddler
(mode 0750). Replace <version> with the approved artifact version.
Verify the artifact checksum against trusted release metadata before copying
it to /opt/riddler/releases/<version>/riddler-server.jar (root-owned, 0644).
Set /opt/riddler/current to a symlink to that release. Copy
deploy/linux/server.env.example to /etc/riddler/server.env (root:root, 0600);
fill in real credentials and issuer values, no development defaults.
Use the documented offline CAS or CAS-S3 initialization as the service user,
with the same environment and namespace configuration. Never initialize an
existing namespace. Do not source untrusted environment files as shell code.

Install deploy/linux/riddler.service in /etc/systemd/system/riddler.service.
Review local paths, Java location, SELinux labels and storage mount access.
The unit assumes all writable local data is under /var/lib/riddler; adjust
explicit writable paths only if needed. Processing plugins are excluded.
Then, on the target host during qualification:

    systemd-analyze verify /etc/systemd/system/riddler.service
    systemctl daemon-reload
    systemctl start riddler
    systemctl status riddler
    journalctl -u riddler --since today
    curl -f http://127.0.0.1:7070/health/live

Liveness alone is insufficient: exercise authenticated upload/download/delete
with disposable content and verify storage health before enabling service at
boot. The 180 second stop budget is provisional; measure complete drain under
load. Do not restart or migrate until termination and ownership are confirmed.

## Upgrade and rollback
Stage the new artifact in a separate immutable release directory. Record
previous artifact checksum and config. Review schema and namespace
compatibility; stop proxy admission, stop service, verify no writers and
take coordinated offline database and binary backup. Switch current symlink
while stopped, start and perform authenticated smoke and integrity checks.
Retain previous artifact and backup. If qualification fails, stop new
version and restore matched database and binary backup if schemas or data
changed; binary-only rollback is allowed only with proven compatibility.
Never start two versions against the same namespace. Validate rollback in
an isolated environment first.

## Logs
SLF4J simple logger and JUL write to stderr. Journald manages collection and
retention. Override SLF4J with JVM system properties and JUL with
-Djava.util.logging.config.file=... before -jar via a reviewed unit drop-in.
Keep log access restricted; avoid debug/wire logging with real credentials.
Do not place tokens or passwords in command line arguments or proxy logs.
Review journal storage limits and rotation on the target host.
