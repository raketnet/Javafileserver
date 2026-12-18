#!/usr/bin/env python3
"""Package an existing JAR; no compilation, network access or test execution."""
import argparse
import hashlib
import io
import json
from pathlib import Path
import re
import tarfile
import zipfile

ROOT = Path(__file__).resolve().parents[1]
FILES = {
    "deploy/linux/riddler.service": 0o644,
    "deploy/linux/server.env.example": 0o600,
    "deploy/linux/run.sh": 0o755,
    "docs/linux-installation.md": 0o644,
    "docs/release-readiness.md": 0o644,
    "README.md": 0o644,
}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("jar", type=Path)
    parser.add_argument("--version", required=True)
    parser.add_argument("--commit", required=True, help="Source commit supplied by artifact producer")
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    if not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9._-]{0,79}", args.version):
        parser.error("Invalid version")
    if not re.fullmatch(r"[0-9a-f]{40}", args.commit):
        parser.error("Expected full lowercase Git SHA")
    if not args.jar.is_file():
        parser.error("Prebuilt JAR required")
    with zipfile.ZipFile(args.jar) as jar:
        if "META-INF/MANIFEST.MF" not in jar.namelist():
            parser.error("JAR manifest missing")
        if "dk/dc/riddler/server/Application.class" not in jar.namelist():
            parser.error("Server entrypoint missing")
    payload = {"riddler-server.jar": (args.jar.read_bytes(), 0o644)}
    for name, mode in FILES.items():
        payload[name] = ((ROOT / name).read_bytes(), mode)
    manifest = {
        "version": args.version,
        "source_commit_claim": args.commit,
        "qualification": "unverified candidate",
        "files": {name: {"sha256": hashlib.sha256(data).hexdigest(), "bytes": len(data)}
                  for name, (data, _) in sorted(payload.items())},
    }
    payload["release-manifest.json"] = (json.dumps(manifest, indent=2).encode() + b"\n", 0o644)
    prefix = "riddler-" + args.version
    args.output.mkdir(parents=True, exist_ok=True)
    archive_path = args.output / (prefix + "-linux.tar.gz")
    checksum_path = args.output / (archive_path.name + ".sha256")
    if archive_path.exists() or checksum_path.exists():
        parser.error("Output already exists; choose a fresh directory")
    with tarfile.open(archive_path, "x:gz") as archive:
        for name, (data, mode) in sorted(payload.items()):
            entry = tarfile.TarInfo(prefix + "/" + name)
            entry.size = len(data)
            entry.mode = mode
            entry.mtime = 0
            archive.addfile(entry, io.BytesIO(data))
    with checksum_path.open("x", encoding="ascii") as output:
        output.write(hashlib.sha256(archive_path.read_bytes()).hexdigest() + "  " + archive_path.name + "\n")
    print(archive_path)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
