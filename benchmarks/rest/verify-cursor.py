"""End-to-end cursor contract against an isolated empty CAS namespace."""
import json
import os
import urllib.error
import urllib.parse
import urllib.request
import uuid

base = os.environ["BASE_URL"]
assert base in ("http://127.0.0.1:17070", "http://127.0.0.1:17071")
token = os.environ.get("JWT_TOKEN")
headers = {"Authorization": "Bearer " + token} if token else {}
api = "/api/v1/files"


def request(path, method="GET", data=None, extra=None, expected=200):
    req = urllib.request.Request(base + path, data=data, method=method,
                                 headers=headers | (extra or {}))
    try:
        with urllib.request.urlopen(req, timeout=30) as response:
            status, body = response.status, response.read()
    except urllib.error.HTTPError as error:
        status, body = error.code, error.read()
    assert status == expected, f"{method} {path.split('?')[0]}: {status}, expected {expected}"
    return json.loads(body) if body and status == 200 or status == 201 else None


def upload(index):
    boundary = uuid.uuid4().hex
    data = (f"--{boundary}\r\nContent-Disposition: form-data; name=\"file\"; "
            f"filename=\"fixture-{index}.bin\"\r\nContent-Type: application/octet-stream\r\n\r\n"
            f"cursor fixture {index}\r\n--{boundary}--\r\n").encode()
    return request(api, "POST", data, {"Content-Type": "multipart/form-data; boundary=" + boundary}, 201)


def page(cursor=None):
    query = {"limit": 2}
    if cursor is not None:
        query["cursor"] = cursor
    result = request(api + "/page?" + urllib.parse.urlencode(query))
    assert len(result["files"]) <= 2
    return result


assert request(api + "?limit=1") == []
ids = []
try:
    for index in range(7):
        ids.append(upload(index)["id"])
    expected = request(api + "?limit=100")
    assert len(expected) == 7
    first = page()
    assert first["files"] == expected[:2]
    cursor = first["nextCursor"]
    assert isinstance(cursor, str) and len(cursor) == 39
    removed = first["files"][-1]["id"]
    request(api + "/" + removed, "DELETE", expected=204)
    ids.remove(removed)
    actual = []
    for _ in range(5):
        result = page(cursor)
        actual.extend(result["files"])
        cursor = result.get("nextCursor")
        if cursor is None:
            break
    assert cursor is None
    assert actual == expected[2:]
    for query in ("cursor=invalid", "limit=0", "limit=101", "offset=0"):
        request(api + "/page?" + query, expected=400)
finally:
    for file_id in ids:
        request(api + "/" + file_id, "DELETE", expected=204)
assert page()["files"] == []
assert request(api + "?limit=1") == []
print("Cursor contract passed: ordering, deleted cursor, limits, malformed token, cleanup")
