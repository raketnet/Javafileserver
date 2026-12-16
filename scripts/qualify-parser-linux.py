"""Administrator-only qualification of a transient systemd parser profile.
Not a production launcher. Run on a disposable Linux VM with systemd and cgroup v2.
"""
import os
import pathlib
import subprocess
import sys
import time
import uuid

if sys.platform != "linux" or os.geteuid() != 0:
    raise SystemExit("Requires root on a disposable systemd Linux qualification host")
if not pathlib.Path("/sys/fs/cgroup/cgroup.controllers").is_file():
    raise SystemExit("Unified cgroup v2 required")

# Probe the effective kernel settings inside the service, rather than relying
# only on systemd accepting a unit property.
probe = r"""
import os, pathlib, socket
assert os.geteuid() != 0
status = dict(line.split(':', 1) for line in pathlib.Path('/proc/self/status').read_text().splitlines() if ':' in line)
assert int(status['CapEff'].strip(), 16) == 0
assert int(status['CapBnd'].strip(), 16) == 0
assert status['NoNewPrivs'].strip() == '1'
assert status['Seccomp'].strip() == '2'
path = pathlib.Path('/proc/self/cgroup').read_text().strip().split(':', 2)[2]
group = pathlib.Path('/sys/fs/cgroup') / path.lstrip('/')
assert (group / 'memory.max').read_text().strip() == '268435456'
assert (group / 'memory.swap.max').read_text().strip() == '0'
assert (group / 'pids.max').read_text().strip() == '64'
quota, period = map(int, (group / 'cpu.max').read_text().split())
assert quota == period
for family in (socket.AF_INET, socket.AF_INET6):
    try:
        sock = socket.socket(family, socket.SOCK_STREAM)
    except OSError:
        continue
    sock.close()
    raise AssertionError('Network socket creation not blocked')
assert not pathlib.Path('/root/.ssh').exists()
assert not pathlib.Path('/run/systemd/private').exists()
print('Effective resource and security probe passed', flush=True)
"""
properties = [
    "DynamicUser=yes", "MemoryMax=268435456", "MemorySwapMax=0",
    "CPUQuota=100%", "TasksMax=64", "RuntimeMaxSec=30s",
    "PrivateNetwork=yes", "PrivateDevices=yes", "ProtectSystem=strict",
    "ProtectHome=yes", "NoNewPrivileges=yes", "CapabilityBoundingSet=",
    "AmbientCapabilities=", "ProtectControlGroups=yes",
    "ProtectKernelTunables=yes", "ProtectKernelModules=yes",
    "ProtectKernelLogs=yes", "RestrictSUIDSGID=yes",
    "RestrictNamespaces=yes", "RestrictRealtime=yes",
    "RestrictAddressFamilies=AF_UNIX", "KillMode=control-group",
    "TimeoutStopSec=2s", "UMask=0077",
    "TemporaryFileSystem=/tmp:rw,nosuid,nodev,noexec,size=32M",
    "TemporaryFileSystem=/run:ro,nosuid,nodev,noexec,size=1M",
    "InaccessiblePaths=/var/tmp",
    "SystemCallFilter=~@mount @reboot @swap @raw-io @privileged",
]
def isolated_run(argv, **kwargs):
    unit = "riddler-parser-probe-" + uuid.uuid4().hex + ".service"
    command = ["systemd-run", "--quiet", "--wait", "--pipe", "--collect",
               "--unit=" + unit]
    for prop in properties:
        command.extend(["--property", prop])
    try:
        return subprocess.run(command + argv, timeout=40, **kwargs)
    finally:
        subprocess.run(["systemctl", "stop", unit], timeout=10, check=False,
                       stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)


def negative_probe(code, expected):
    # Retain failed unit until its Result is inspected; do not treat arbitrary
    # startup failure as successful enforcement.
    unit = "riddler-parser-negative-" + uuid.uuid4().hex + ".service"
    command = ["systemd-run", "--quiet", "--wait", "--pipe", "--unit=" + unit]
    for prop in properties:
        command.extend(["--property", prop])
    try:
        result = subprocess.run(command + ["/usr/bin/python3", "-I", "-c", code],
                                capture_output=True, timeout=40)
        assert result.returncode != 0, "Negative probe unexpectedly succeeded"
        assert b"READY" in result.stdout.splitlines(), "Probe never reached workload"
        state = subprocess.check_output(
            ["systemctl", "show", unit, "--property=Result", "--value"],
            timeout=5, text=True).strip()
        assert state == expected, f"Unexpected unit result: {state}"
    finally:
        subprocess.run(["systemctl", "stop", unit], timeout=10, check=False)
        subprocess.run(["systemctl", "reset-failed", unit], timeout=10, check=False)


def descendant_probe():
    # The child keeps running after the leader exits. Track its kernel identity
    # using PID plus start time, so PID reuse cannot produce a false failure.
    code = """
import os, time, pathlib
pid = os.fork()
if pid == 0:
    time.sleep(60)
    os._exit(0)
stat = pathlib.Path(f'/proc/{pid}/stat').read_text()
print(f'{pid} {stat.rsplit(")", 1)[1].split()[19]}', flush=True)
os._exit(0)
"""
    result = isolated_run(["/usr/bin/python3", "-I", "-c", code],
                          capture_output=True, check=True)
    pid, started = result.stdout.decode("ascii").strip().split()
    assert pid.isdecimal() and started.isdecimal()
    path = pathlib.Path("/proc") / pid / "stat"
    deadline = time.monotonic() + 5
    while time.monotonic() < deadline:
        try:
            fields = path.read_text().rsplit(")", 1)[1].split()
        except FileNotFoundError:
            return
        if fields[19] != started or fields[0] == "Z":
            return
        time.sleep(0.05)
    raise AssertionError("Live descendant remained after unit cleanup")


if __name__ == "__main__":
    isolated_run(["/usr/bin/python3", "-I", "-c", probe], check=True)
    negative_probe("import time; print('READY', flush=True); time.sleep(60)", "timeout")
    negative_probe(
        "print('READY', flush=True); blocks=[]; "
        "exec('for _ in range(40): blocks.append(bytearray(8*1024*1024))')",
        "oom-kill")
    descendant_probe()
    print("Systemd resource and descendant probes passed; full containment qualification still required")
