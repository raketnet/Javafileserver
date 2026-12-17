#!/usr/bin/env bash
# Qualification only: use a disposable CI runner and its locally built parser image.
set -euo pipefail
runtime="${1:?docker or podman required}"
case "$runtime" in docker|podman) ;; *) exit 2 ;; esac
image="$("$runtime" image inspect --format '{{.Id}}' riddler-parser:qualification)"
image="${image#sha256:}"
[[ "$image" =~ ^[a-f0-9]{64}$ ]]
name="riddler-parser-probe-$(cat /proc/sys/kernel/random/uuid)"
cleanup() {
    "$runtime" rm -f "$name" >/dev/null 2>&1 || return 1
}
trap cleanup EXIT
# Override entrypoint only for this trusted qualification probe.
timeout 30s "$runtime" run --name "$name" --pull=never --network=none --read-only \
    --cap-drop=ALL --security-opt=no-new-privileges --memory=256m --memory-swap=256m \
    --cpus=1 --pids-limit=64 --tmpfs /tmp:rw,noexec,nosuid,nodev,size=32m \
    --user=10001:10001 --log-driver=none --entrypoint /bin/sh "sha256:$image" -ec '
    test "$(id -u)" = 10001
    test "$(id -g)" = 10001
    test "$(cat /sys/fs/cgroup/memory.max)" = 268435456
    test "$(cat /sys/fs/cgroup/memory.swap.max)" = 0
    test "$(cat /sys/fs/cgroup/pids.max)" = 64
    read quota period < /sys/fs/cgroup/cpu.max
    test "$quota" != max
    test "$quota" -eq "$period"
    test "$(awk "/^CapEff:/ {print \$2}" /proc/self/status)" = 0000000000000000
    test "$(awk "/^NoNewPrivs:/ {print \$2}" /proc/self/status)" = 1
    test "$(ls /sys/class/net)" = lo
    awk '\''$2 == "/" {n=split($4,a,","); for(i=1;i<=n;i++) if(a[i]=="ro") ok=1} END{exit !ok}'\'' /proc/mounts
    awk '\''$2 == "/tmp" {n=split($4,a,","); for(i=1;i<=n;i++) opt[a[i]]=1; found=1} END{exit !(found && opt["rw"] && opt["nosuid"] && opt["nodev"] && opt["noexec"])}'\'' /proc/mounts
    touch /tmp/riddler-probe
    rm /tmp/riddler-probe
    test "$(df -Pk /tmp | awk "NR==2 {print \$2}")" -eq 32768
    echo "Effective container policy probe passed"
'
cleanup
trap - EXIT
test -z "$("$runtime" ps -a --filter "name=$name" --format '{{.ID}}')"
