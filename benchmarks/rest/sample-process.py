"""Sample a single Linux JVM process, not its children or storage services."""
import csv
import os
from pathlib import Path
import sys
import time

pid = int(sys.argv[1])
root = Path("/proc") / str(pid)
interval = 1.0
clock_ticks = os.sysconf("SC_CLK_TCK")


def fields(name):
    return dict(line.split(":", 1) for line in (root / name).read_text().splitlines() if ":" in line)


with open(sys.argv[2], "w", newline="") as output:
    writer = csv.writer(output)
    writer.writerow(["elapsed_seconds", "cpu_seconds", "rss_kib", "threads",
                     "read_bytes", "write_bytes"])
    start = time.monotonic()
    while True:
        try:
            # comm can contain spaces and parentheses; parse after the last ')'.
            stat = (root / "stat").read_text().rsplit(")", 1)[1].split()
            status = fields("status")
            io = fields("io")
            writer.writerow([round(time.monotonic() - start, 3),
                             (int(stat[11]) + int(stat[12])) / clock_ticks,
                             int(status["VmRSS"].split()[0]), int(status["Threads"]),
                             int(io["read_bytes"]), int(io["write_bytes"])])
            output.flush()
        except (FileNotFoundError, ProcessLookupError):
            break
        time.sleep(interval)
