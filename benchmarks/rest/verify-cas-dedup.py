"""Verify live CAS references against the catalog and actual local blob bytes.

Only for a disposable development-mode CAS namespace on loopback.
"""
import hashlib
import json
import os
from pathlib import Path
import subprocess
import time
import urllib.request
import uuid

BASE = "http://127.0.0.1:17070/api/v1/files"
ROOT = Path(os.environ["STORAGE_PATH"])
TENANT = str(uuid.UUID(os.environ["CAS_TENANT_ID"]))
PAYLOAD = bytes(range(256)) * 16
CHECKSUM = hashlib.sha256(PAYLOAD).hexdigest()


def query(sql):
    env = dict(os.environ, PGPASSWORD=os.environ["DB_PASSWORD"])
    return subprocess.check_output(
        ["psql", "-XAt", "-v", "ON_ERROR_STOP=1", "-h", "127.0.0.1",
         "-p", "5432", "-U", os.environ["DB_USER"], "-d", "riddler", "-c", sql],
        env=env, text=True, timeout=10,
    ).strip()


def request(method, suffix="", body=None, headers=None, status=200):
    req = urllib.request.Request(BASE + suffix, data=body,
                                 headers=headers or {}, method=method)
    with urllib.request.urlopen(req, timeout=15) as response:
        assert response.status == status, response.status
        return response.read()


def upload(payload):
    boundary = "riddler-" + uuid.uuid4().hex
    body = (f"--{boundary}\r\nContent-Disposition: form-data; name=\"file\"; "
            f"filename=\"fixture.bin\"\r\nContent-Type: application/octet-stream\r\n\r\n").encode()
    body += payload + f"\r\n--{boundary}--\r\n".encode()
    record = json.loads(request("POST", body=body,
                                 headers={"Content-Type": f"multipart/form-data; boundary={boundary}"},
                                 status=201))
    assert record["checksum"] == hashlib.sha256(payload).hexdigest()
    assert record["size"] == len(payload)
    return str(uuid.UUID(record["id"]))


def active_blob():
    rows = query(f"SELECT blob_id FROM riddler_cas_active WHERE tenant_id='{TENANT}' "
                 f"AND checksum='{CHECKSUM}' AND size_bytes={len(PAYLOAD)}").splitlines()
    assert len(rows) == 1, rows
    return str(uuid.UUID(rows[0]))


def references(blob):
    return query(f"SELECT file_id FROM riddler_cas_reference WHERE tenant_id='{TENANT}' "
                 f"AND blob_id='{blob}' ORDER BY file_id").splitlines()


def main():
    assert request("GET") == b"[]"
    ids = []
    try:
        for _ in range(3):
            ids.append(upload(PAYLOAD))
        assert len(set(ids)) == 3
        blob = active_blob()
        assert set(references(blob)) == set(ids)
        path = ROOT / (blob + ".blob")
        assert path.read_bytes() == PAYLOAD
        # A distinct payload must map to a distinct active generation.
        other = upload(PAYLOAD + b"x")
        ids.append(other)
        other_blob = query(f"SELECT blob_id FROM riddler_cas_reference WHERE file_id='{other}'")
        assert other_blob != blob and other_blob
        assert (ROOT / (str(uuid.UUID(other_blob)) + ".blob")).read_bytes() == PAYLOAD + b"x"
        first = ids.pop(0)
        request("DELETE", "/" + first, status=204)
        assert active_blob() == blob and path.read_bytes() == PAYLOAD
        assert set(references(blob)) == set(ids[:2])
        for file_id in ids[:2]:
            assert request("GET", "/" + file_id) == PAYLOAD
        for file_id in ids.copy():
            request("DELETE", "/" + file_id, status=204)
            ids.remove(file_id)
        assert not references(blob)
        assert query(f"SELECT count(*) FROM riddler_cas_active WHERE blob_id='{blob}'") == "0"
        deadline = time.monotonic() + 40
        while time.monotonic() < deadline:
            state = query(f"SELECT state FROM riddler_cas_blob WHERE blob_id='{blob}'")
            if state == "CLEANED" and not path.exists():
                break
            time.sleep(0.5)
        else:
            raise AssertionError("Retired shared blob was not physically reclaimed")
        assert request("GET") == b"[]"
        print("Verified three references to one active physical generation, distinct content, "
              "shared-reader survival and last-reference physical reclamation")
    finally:
        for file_id in ids:
            request("DELETE", "/" + file_id, status=204)


if __name__ == "__main__":
    main()
