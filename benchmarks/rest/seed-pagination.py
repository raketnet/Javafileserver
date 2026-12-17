"""Provision real files through the disposable development HTTP API."""
import concurrent.futures
import json
import urllib.request

base = "http://127.0.0.1:17070/api/v1/files"

def upload(i):
    boundary = "riddler-benchmark-boundary"
    body = (f"--{boundary}\r\nContent-Disposition: form-data; name=\"file\"; "
            f"filename=\"fixture-{i}.bin\"\r\nContent-Type: application/octet-stream\r\n\r\n"
            f"fixture-{i}\r\n--{boundary}--\r\n").encode()
    req = urllib.request.Request(base, data=body, headers={
        "Content-Type": "multipart/form-data; boundary=" + boundary})
    with urllib.request.urlopen(req, timeout=60) as response:
        assert response.status == 201
        return json.load(response)["id"]

with concurrent.futures.ThreadPoolExecutor(max_workers=4) as pool:
    ids = list(pool.map(upload, range(1000)))
assert len(set(ids)) == 1000
print("Provisioned 1000 real files")
