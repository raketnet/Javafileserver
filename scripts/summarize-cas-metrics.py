"""Summarize measured-window Prometheus timer deltas; standard library only."""
import csv
import pathlib
import re
import sys

PATTERN = re.compile(r'^riddler_cas_stage_duration_seconds_(count|sum)\{([^}]*)\}\s+(\S+)')
LABEL = re.compile(r'(\w+)="([^"]*)"')

def read(path):
    result = {}
    for line in path.read_text().splitlines():
        match = PATTERN.match(line)
        if match:
            kind, tags, value = match.groups()
            labels = dict(LABEL.findall(tags))
            key = (labels["stage"], labels["outcome"], kind)
            if key in result:
                raise ValueError(f"Duplicate series in {path}: {key}")
            result[key] = float(value)
    return result

def summarize(before, after):
    if not before or before.keys() != after.keys():
        raise ValueError("Missing or changed stage timer series")
    for stage, outcome in sorted({(s, o) for s, o, _ in before}):
        count = after[stage, outcome, "count"] - before[stage, outcome, "count"]
        seconds = after[stage, outcome, "sum"] - before[stage, outcome, "sum"]
        if count < 0 or seconds < -1e-9 or not count.is_integer():
            raise ValueError(f"Invalid timer delta: {stage}/{outcome}")
        seconds = max(0, seconds)
        yield stage, outcome, int(count), round(seconds * 1000, 6), (
            round(seconds * 1000 / count, 6) if count else ""
        )

def main(root):
    root = pathlib.Path(root)
    writer = csv.writer(sys.stdout, lineterminator="\n")
    writer.writerow(["scenario", "stage", "outcome", "count", "total_ms", "mean_ms"])
    files = sorted(root.glob("*-before.prom"))
    if not files:
        raise ValueError("No benchmark metric snapshots")
    expected = {p.name.removesuffix("-before.prom") for p in files}
    actual = {p.name.removesuffix("-after.prom") for p in root.glob("*-after.prom")}
    if expected != actual:
        raise ValueError("Unpaired metric snapshots")
    for path in files:
        scenario = path.name.removesuffix("-before.prom")
        for row in summarize(read(path), read(root / (scenario + "-after.prom"))):
            writer.writerow([scenario, *row])

if __name__ == "__main__":
    main(sys.argv[1])
