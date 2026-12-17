"""Encode a synthetic PostgreSQL fixture position in the v1 cursor format."""
import base64
import datetime
import json
import struct
import sys
import uuid

row = json.load(sys.stdin)[0]
time = datetime.datetime.fromisoformat(row["createdAt"].replace("Z", "+00:00"))
epoch = datetime.datetime(1970, 1, 1, tzinfo=datetime.timezone.utc)
delta = time - epoch
seconds = delta.days * 86400 + delta.seconds
raw = struct.pack(">BqI", 1, seconds, time.microsecond * 1000)
raw += uuid.UUID(row["id"]).bytes
print(base64.urlsafe_b64encode(raw).decode().rstrip("="))
