"""Extract measured planning/execution times and buffer counts from psql output."""
import csv
import json
from pathlib import Path
import re
import sys

root = Path(sys.argv[1])
decoder = json.JSONDecoder()
rows = []
for path in sorted(root.glob("plans-*-*.txt")):
    match = re.fullmatch(r"plans-(\d+)-(\d+)\.txt", path.name)
    if not match:
        continue
    size, repetition = map(int, match.groups())
    content = path.read_text()
    sections = re.split(r"^=== (.*?) ===\s*$", content, flags=re.MULTILINE)
    for name, body in zip(sections[1::2], sections[2::2]):
        if name == "relation sizes":
            continue
        # psql unaligned mode emits the original JSON without table decoration.
        start = body.index("[")
        plan, _ = decoder.raw_decode(body[start:])
        report = plan[0]
        node = report["Plan"]
        rows.append([size, repetition, name, report["Planning Time"],
                     report["Execution Time"], node["Actual Rows"],
                     node.get("Shared Hit Blocks", 0), node.get("Shared Read Blocks", 0)])
assert len(rows) == 30, f"Expected 30 measured plans, got {len(rows)}"
with (root / "summary.csv").open("w", newline="") as output:
    writer = csv.writer(output)
    writer.writerow(["catalog_operations", "repetition", "query", "planning_ms",
                     "execution_ms", "returned_rows", "shared_hit_blocks", "shared_read_blocks"])
    writer.writerows(rows)
for row in rows:
    print(*row, sep=",")
