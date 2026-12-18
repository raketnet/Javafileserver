import base64
import pathlib
import struct
import subprocess
import sys

script = pathlib.Path(__file__).with_name("fixture-cursor.py")
for value, seconds, nanos in [
    ('1767225600.123456000', 1767225600, 123456000),
    ('"2026-01-01T00:00:00.123456Z"', 1767225600, 123456000),
    ('-0.123456', -1, 876544000),
    ('0', 0, 0),
]:
    data = '[{"createdAt":' + value + ',"id":"00000000-0000-0000-0000-000000000001"}]'
    token = subprocess.check_output([sys.executable, str(script)], input=data, text=True).strip()
    assert len(token) == 39
    raw = base64.urlsafe_b64decode(token + "=")
    assert struct.unpack(">BqI", raw[:13]) == (1, seconds, nanos)
    assert raw[13:] == bytes(15) + b"\x01"
print("Fixture cursor precision tests passed")
