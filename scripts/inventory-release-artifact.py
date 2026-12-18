#!/usr/bin/env python3
"""Read-only inventory of a prebuilt JAR; no build, extraction or network."""
import argparse
import collections
import hashlib
import json
from pathlib import Path
import zipfile


def inventory(path):
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    with zipfile.ZipFile(path) as archive:
        names = archive.namelist()
        counts = collections.Counter(names)
        manifests = [n for n in names if n == "META-INF/MANIFEST.MF"]
        providers = sorted(n for n in names if n.startswith("META-INF/services/") and not n.endswith("/"))
        notices = sorted(n for n in names if any(word in n.upper().split("/")[-1]
                         for word in ("LICENSE", "NOTICE", "COPYING")))
        return {
            "artifact": path.name,
            "sha256": digest.hexdigest(),
            "bytes": path.stat().st_size,
            "entries": len(names),
            "duplicate_entries": sorted(n for n, count in counts.items() if count > 1),
            "manifest_present": len(manifests) == 1,
            "service_descriptors": providers,
            "license_notice_paths": notices,
            "maven_metadata": sorted(n for n in names if n.startswith("META-INF/maven/") and n.endswith("/pom.properties")),
            "limitations": "Inventory only; does not establish dependency completeness, license compliance, provenance or vulnerability status."
        }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("jar", type=Path)
    args = parser.parse_args()
    result = inventory(args.jar)
    print(json.dumps(result, indent=2))
    return 1 if result["duplicate_entries"] or not result["manifest_present"] else 0


if __name__ == "__main__":
    raise SystemExit(main())
