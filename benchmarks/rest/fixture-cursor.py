"""Encode a synthetic PostgreSQL fixture position in the v1 cursor format."""
import base64
import datetime
import decimal
import json
import struct
import sys
import uuid

row = json.load(sys.stdin, parse_float=decimal.Decimal)[0]
value = row["createdAt"]
if isinstance(value, str):
    time = datetime.datetime.fromisoformat(value.replace("Z", "+00:00"))
    epoch = datetime.datetime(1970, 1, 1, tzinfo=datetime.timezone.utc)
    delta = time - epoch
    seconds = delta.days * 86400 + delta.seconds
    nanos = time.microsecond * 1000
else:
    # Jackson serializes Instant as decimal epoch seconds. Never round via float.
    value = decimal.Decimal(value)
    seconds = int(value.to_integral_value(rounding=decimal.ROUND_FLOOR))
    fraction = (value - seconds) * 1000000000
    assert fraction == fraction.to_integral_value()
    nanos = int(fraction)
assert 0 <= nanos < 1000000000 and nanos % 1000 == 0
raw = struct.pack(">BqI", 1, seconds, nanos)
raw += uuid.UUID(row["id"]).bytes
print(base64.urlsafe_b64encode(raw).decode().rstrip("="))
