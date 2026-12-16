"""Exercise the packaged parser over RDP1, without test classpath or Docker."""
import json
import pathlib
import struct
import subprocess
import tempfile

root = pathlib.Path(__file__).resolve().parents[1]
jar = root / "riddler-parser-runtime/target/riddler-parser-runtime-3.0.0-SNAPSHOT-standalone.jar"
assert jar.is_file(), "Standalone parser artifact missing"
with tempfile.TemporaryDirectory() as work:
    def exchange(data):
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
    rejected = exchange(b"%PDF-1.7\n")
    assert rejected.returncode != 0 and not rejected.stdout
    assert extract(b"Hello world\n")["text"] == "Hello world\n"
print("Standalone parser smoke test passed")
