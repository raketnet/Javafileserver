"""Print deterministic vulnerability and license inventory summaries without hiding findings."""
import collections
import json
import pathlib
import sys

root = pathlib.Path(sys.argv[1])
for name in ("maven", "seaweedfs"):
    report = json.loads((root / (name + "-vulnerabilities.json")).read_text())
    findings = {}
    for result in report.get("Results", []):
        for v in result.get("Vulnerabilities") or []:
            key = (v.get("VulnerabilityID"), v.get("PkgName"), v.get("InstalledVersion"))
            findings[key] = v
    print(name, "unique findings", len(findings),
          dict(collections.Counter(v.get("Severity", "UNKNOWN") for v in findings.values())))
    for key, v in sorted(findings.items(), key=lambda item: str(item[0])):
        print(name, *key, v.get("Severity", "UNKNOWN"), "fixed:", v.get("FixedVersion") or "not listed")
bom = json.loads((root / "bom.json").read_text())
licenses = collections.Counter()
for component in bom.get("components", []):
    values = []
    for entry in component.get("licenses") or []:
        license = entry.get("license") or {}
        values.append(entry.get("expression") or license.get("id") or license.get("name") or "UNKNOWN")
    licenses.update(values or ["UNKNOWN"])
    print("LICENSE", component.get("group", ""), component.get("name"), component.get("version"), "; ".join(values or ["UNKNOWN"]))
print("License declarations:", dict(licenses))
print("Image digest:", (root / "seaweedfs-digest.json").read_text().strip())
