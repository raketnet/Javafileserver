"""Exercise the packaged parser over RDP1, without test classpath or Docker."""
import json
import pathlib
import struct
import subprocess
import tempfile
import argparse
import shutil
import importlib.util
import uuid
import re
import time
import csv
import random
import math
import concurrent.futures

root = pathlib.Path(__file__).resolve().parents[1]
jar = root / "riddler-parser-runtime/target/riddler-parser-runtime-3.0.0-SNAPSHOT-standalone.jar"
assert jar.is_file(), "Standalone parser artifact missing"
parser = argparse.ArgumentParser()
mode = parser.add_mutually_exclusive_group()
mode.add_argument("--container", choices=["podman", "docker"], help="Local container qualification")
mode.add_argument("--systemd", action="store_true", help="Administrator-only disposable Linux qualification")
parser.add_argument('--benchmark', type=pathlib.Path, help='Write repeated synthetic extraction timings to CSV')
parser.add_argument('--concurrency-benchmark', type=pathlib.Path, help='Measure concurrent isolated extraction batches')
parser.add_argument('--resource-benchmark', type=pathlib.Path, help='Capture Docker cgroup memory peaks after each synthetic extraction')
args = parser.parse_args()
if args.resource_benchmark and args.container != 'docker':
    parser.error('Resource benchmark requires Docker and Linux cgroup v2')
if args.concurrency_benchmark and not args.container:
    parser.error('Concurrent benchmark requires local container isolation')
if args.benchmark and args.systemd:
    parser.error('Benchmark supports standalone and local container modes only')
if args.container:
    runtime = shutil.which(args.container)
    assert runtime, 'Container runtime unavailable'
    image = subprocess.check_output([runtime, 'image', 'inspect', '--format', '{{.Id}}', 'riddler-parser:qualification'], text=True, timeout=15).strip()
    if re.fullmatch(r'[a-f0-9]{64}', image):
        image = 'sha256:' + image
    assert re.fullmatch(r'sha256:[a-f0-9]{64}', image), 'Expected immutable local image ID'
if args.systemd:
    spec = importlib.util.spec_from_file_location("qualification", root / "scripts/qualify-parser-linux.py")
    qualification = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(qualification)
    java = shutil.which("java")
    assert java, "Java executable unavailable"
def sample_pdf():
    """Generate a deterministic, valid one-page PDF without external dependencies."""
    stream = b"BT /F1 12 Tf 40 700 Td (Riddler PDF smoke test) Tj ET"
    objects = [
        b"<< /Type /Catalog /Pages 2 0 R >>",
        b"<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
        b"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Resources << /Font << /F1 4 0 R >> >> /Contents 5 0 R >>",
        b"<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>",
        b"<< /Length " + str(len(stream)).encode() + b" >>\nstream\n" + stream + b"\nendstream",
    ]
    pdf = bytearray(b"%PDF-1.4\n")
    offsets = []
    for index, obj in enumerate(objects, 1):
        offsets.append(len(pdf))
        pdf.extend(f"{index} 0 obj\n".encode() + obj + b"\nendobj\n")
    xref = len(pdf)
    pdf.extend(f"xref\n0 {len(objects)+1}\n0000000000 65535 f \n".encode())
    for offset in offsets:
        pdf.extend(f"{offset:010d} 00000 n \n".encode())
    pdf.extend(f"trailer\n<< /Size {len(objects)+1} /Root 1 0 R >>\nstartxref\n{xref}\n%%EOF\n".encode())
    return bytes(pdf)


with tempfile.TemporaryDirectory(prefix="riddler-parser-", dir="/var/lib" if args.systemd else None) as work:
    if args.systemd:
        pathlib.Path(work).chmod(0o755)
        staged = pathlib.Path(work) / "parser.jar"
        shutil.copyfile(jar, staged)
        staged.chmod(0o644)

    def exchange(data):
        if args.container:
            name = "riddler-parser-" + uuid.uuid4().hex
            try:
                return subprocess.run(
                    [runtime, "run", "--name", name, "--pull=never", "-i",
                     "--network=none", "--read-only", "--cap-drop=ALL",
                     "--security-opt=no-new-privileges", "--memory=256m",
                     "--memory-swap=256m", "--cpus=1", "--pids-limit=64",
                     "--tmpfs", "/tmp:rw,noexec,nosuid,nodev,size=32m",
                     "--user=10001:10001", "--log-driver=none", image],
                    input=struct.pack(">Iq", 0x52445031, len(data)) + data,
                    stdout=subprocess.PIPE, stderr=subprocess.PIPE,
                    timeout=30, check=False,
                )
            finally:
                subprocess.run([runtime, "rm", "-f", name], check=True,
                               stdout=subprocess.DEVNULL, timeout=10)
        if args.systemd:
            return qualification.isolated_run(
                [java, "-XX:+UseSerialGC", "-XX:ActiveProcessorCount=1", "-Xmx128m",
                 "-Djava.io.tmpdir=/tmp", "-jar", str(staged)],
                input=struct.pack(">Iq", 0x52445031, len(data)) + data,
                stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=False,
            )
        return subprocess.run(
            ["java", "-Xmx128m", "-jar", str(jar)],
            input=struct.pack(">Iq", 0x52445031, len(data)) + data,
            stdout=subprocess.PIPE, stderr=subprocess.PIPE,
            cwd=work, timeout=30, check=False,
        )

    def extract(data):
        result = exchange(data)
        assert result.returncode == 0, "Parser process failed"
        assert 8 <= len(result.stdout) <= 32776, "Invalid response size"
        magic, length = struct.unpack(">II", result.stdout[:8])
        assert magic == 0x52445031 and length == len(result.stdout) - 8
        response = json.loads(result.stdout[8:].decode("utf-8", errors="strict"))
        assert set(response) == {"detectedMimeType", "text", "truncated"}
        return response

    assert extract(b"Hello world\n") == {
        "detectedMimeType": "text/plain", "text": "Hello world\n", "truncated": False
    }
    long_text = extract(b"hello " * 1000)
    assert len(long_text["text"]) == 4096 and long_text["truncated"] is True
    pdf = extract(sample_pdf())
    assert pdf["detectedMimeType"] == "application/pdf"
    assert "Riddler PDF smoke test" in pdf["text"]
    assert pdf["truncated"] is False
    fixtures = jar.parent / "office-smoke-fixtures"
    office_formats = [
        ("sample.docx", "wordprocessingml.document", "Riddler Word smoke test"),
        ("sample.xlsx", "spreadsheetml.sheet", "Riddler Excel smoke test"),
        ("sample.pptx", "presentationml.presentation", "Riddler PowerPoint smoke test"),
    ]
    for filename, mime, expected in office_formats:
        data = (fixtures / filename).read_bytes()
        office = extract(data)
        assert office["detectedMimeType"] == "application/vnd.openxmlformats-officedocument." + mime
        assert expected in office["text"] and office["truncated"] is False
        if filename.endswith(".xlsx"):
            assert "123.0" in office["text"], "Cached formula result missing"
        rejected_office = exchange(data[:100])
        assert rejected_office.returncode != 0 and not rejected_office.stdout
    rejected = exchange(b"%PDF-1.7\n")
    assert rejected.returncode != 0 and not rejected.stdout
    assert extract(b"Hello world\n")["text"] == "Hello world\n"
    if args.benchmark:
        cases = [
            ("text", b"Hello world\n", "text/plain", "Hello world"),
            ("pdf", sample_pdf(), "application/pdf", "Riddler PDF smoke test"),
        ]
        for filename, mime, expected in office_formats:
            cases.append((filename, (fixtures / filename).read_bytes(),
                          "application/vnd.openxmlformats-officedocument." + mime, expected))
        rows = []
        for trial in range(1, 4):
            ordered = list(cases)
            random.Random(42 + trial).shuffle(ordered)
            for name, data, mime, expected in ordered:
                samples = []
                for i in range(10):
                    start = time.perf_counter_ns()
                    response = extract(data)
                    elapsed = time.perf_counter_ns() - start
                    assert response["detectedMimeType"] == mime
                    assert expected in response["text"] and not response["truncated"]
                    samples.append(elapsed)
                    rows.append((args.container or "standalone", trial, name, len(data), i, elapsed))
                samples.sort()
                print(f"PARSER_BENCH,{args.container or 'standalone'},{trial},{name},"
                      f"{samples[4]/1e6:.3f},{samples[math.ceil(.95*len(samples))-1]/1e6:.3f}", flush=True)
        args.benchmark.parent.mkdir(parents=True, exist_ok=True)
        with args.benchmark.open("w", newline="") as output:
            writer = csv.writer(output)
            writer.writerow(["profile", "trial", "format", "input_bytes", "sample", "elapsed_ns"])
            writer.writerows(rows)
        assert len(rows) == 150
    if args.concurrency_benchmark:
        cases = [("text", b"Hello world\n", "text/plain", "Hello world"),
                 ("pdf", sample_pdf(), "application/pdf", "Riddler PDF smoke test")]
        for filename, mime, expected in office_formats:
            cases.append((filename, (fixtures / filename).read_bytes(),
                          "application/vnd.openxmlformats-officedocument." + mime, expected))
        rows = []
        def measured(item):
            name, data, mime, expected = item
            start = time.perf_counter_ns()
            response = extract(data)
            elapsed = time.perf_counter_ns() - start
            assert response["detectedMimeType"] == mime
            assert expected in response["text"] and not response["truncated"]
            return name, elapsed
        for trial in range(1, 3):
            levels = [1, 2, 4, 8]
            random.Random(42 + trial).shuffle(levels)
            for workers in levels:
                workload = cases * 8
                random.Random(100 + trial).shuffle(workload)
                with concurrent.futures.ThreadPoolExecutor(max_workers=workers) as pool:
                    start = time.perf_counter_ns()
                    results = list(pool.map(measured, workload))
                    wall = time.perf_counter_ns() - start
                samples = sorted(elapsed for _, elapsed in results)
                print(f"PARSER_CONCURRENT,{trial},{workers},{len(results)},"
                      f"{len(results)*1e9/wall:.3f},{samples[19]/1e6:.3f},"
                      f"{samples[37]/1e6:.3f},{samples[-1]/1e6:.3f}", flush=True)
                for index, (name, elapsed) in enumerate(results):
                    rows.append((trial, workers, index, name, elapsed, wall))
        assert len(rows) == 320
        args.concurrency_benchmark.parent.mkdir(parents=True, exist_ok=True)
        with args.concurrency_benchmark.open("w", newline="") as output:
            writer = csv.writer(output)
            writer.writerow(["trial", "workers", "sample", "format", "service_ns", "batch_wall_ns"])
            writer.writerows(rows)
    if args.resource_benchmark:
        # Keep the container alive briefly after Java exits, so memory.peak
        # can be read from its own cgroup before container removal.
        # This is a measurement-only wrapper, not the production launcher.
        cases = [("text", b"Hello world\n", "text/plain", "Hello world"),
                 ("pdf", sample_pdf(), "application/pdf", "Riddler PDF smoke test")]
        for filename, mime, expected in office_formats:
            cases.append((filename, (fixtures / filename).read_bytes(),
                          "application/vnd.openxmlformats-officedocument." + mime, expected))
        rows = []
        wrapper = ('java -XX:+UseSerialGC -XX:ActiveProcessorCount=1 -Xmx128m '
                   '-Djava.io.tmpdir=/tmp -jar /app/parser.jar; rc=$?; '
                   'printf "MEMORY_PEAK=" >&2; cat /sys/fs/cgroup/memory.peak >&2 || exit 98; '
                   'exit "$rc"')
        def resource_sample(item):
            name, data, mime, expected = item
            container = "riddler-parser-" + uuid.uuid4().hex
            try:
                result = subprocess.run(
                    [runtime, "run", "--name", container, "--pull=never", "-i",
                     "--network=none", "--read-only", "--cap-drop=ALL",
                     "--security-opt=no-new-privileges", "--memory=256m",
                     "--memory-swap=256m", "--cpus=1", "--pids-limit=64",
                     "--tmpfs", "/tmp:rw,noexec,nosuid,nodev,size=32m",
                     "--user=10001:10001", "--log-driver=none",
                     "--entrypoint", "/bin/sh", image, "-c", wrapper],
                    input=struct.pack(">Iq", 0x52445031, len(data)) + data,
                    stdout=subprocess.PIPE, stderr=subprocess.PIPE, timeout=30, check=False)
                assert result.returncode == 0, "Resource probe failed"
                assert 8 <= len(result.stdout) <= 32776
                magic, length = struct.unpack(">II", result.stdout[:8])
                assert magic == 0x52445031 and length == len(result.stdout) - 8
                response = json.loads(result.stdout[8:].decode("utf-8", errors="strict"))
                assert set(response) == {"detectedMimeType", "text", "truncated"}
                assert response["detectedMimeType"] == mime
                assert expected in response["text"] and not response["truncated"]
                matches = re.findall(rb"(?m)^MEMORY_PEAK=([0-9]+)$", result.stderr)
                assert len(matches) == 1, "Missing cgroup memory peak"
                peak = int(matches[0])
                assert 0 < peak <= 256 * 1024 * 1024, "Unexpected cgroup memory peak"
                return name, peak
            finally:
                subprocess.run([runtime, "rm", "-f", container], check=True,
                               stdout=subprocess.DEVNULL, timeout=10)
        for workers in (1, 2, 4, 8):
            workload = cases * 4
            random.Random(42).shuffle(workload)
            with concurrent.futures.ThreadPoolExecutor(max_workers=workers) as pool:
                results = list(pool.map(resource_sample, workload))
            for index, (name, peak) in enumerate(results):
                rows.append((workers, index, name, peak))
            print(f"PARSER_MEMORY,{workers},{len(results)},"
                  f"{max(peak for _, peak in results)}", flush=True)
        assert len(rows) == 80
        args.resource_benchmark.parent.mkdir(parents=True, exist_ok=True)
        with args.resource_benchmark.open("w", newline="") as output:
            writer = csv.writer(output)
            writer.writerow(["workers", "sample", "format", "cgroup_peak_bytes"])
            writer.writerows(rows)
print("Standalone parser smoke test passed")
