"""Disposable CI-only offline CAS restore drill, using real PostgreSQL and HTTP."""
import hashlib
import json
import os
from pathlib import Path
import shutil
import signal
import subprocess
import tempfile
import time
import urllib.error
import urllib.request

from importlib import import_module

JAR = Path("riddler-server/target/riddler-server-3.0.0-SNAPSHOT.jar").resolve()
REMOTE = os.environ.get("RESTORE_PROFILE") == "cas-s3"
RESULTS = Path("restore-results")
ENV = dict(os.environ, PGPASSWORD="local-dev-only", DB_USER="riddler",
           DB_PASSWORD="local-dev-only", SECURITY_MODE="development",
           STORAGE_TYPE="cas", CAS_SINGLE_HOST="true",
           CAS_TENANT_ID="11111111-1111-4111-8111-111111111111", PORT="17070")


if REMOTE:
    ENV.update(STORAGE_TYPE="cas-s3", CAS_S3_SINGLE_HOST="true",
               S3_ENDPOINT="http://127.0.0.1:8333", S3_REGION="us-east-1",
               S3_PREFIX="blobs/", S3_ACCESS_KEY="test", S3_SECRET_KEY="test",
               S3_ALLOW_HTTP="true", AWS_ACCESS_KEY_ID="test",
               AWS_SECRET_ACCESS_KEY="test", AWS_DEFAULT_REGION="us-east-1",
               AWS_EC2_METADATA_DISABLED="true")


def aws(*args):
    return subprocess.check_output(
        ["aws", "--endpoint-url", ENV["S3_ENDPOINT"], *args],
        env=ENV, timeout=120)


def command(*args):
    subprocess.run(args, env=ENV, check=True, timeout=120)


def db(name, root):
    env = dict(ENV, DB_URL="jdbc:postgresql://127.0.0.1:5432/" + name,
               STORAGE_PATH=str(root))
    if REMOTE:
        env["S3_BUCKET"] = "riddler-restore-source" if name == "riddler" else "riddler-restore-target"
    return env


def start(env, log):
    with log.open("ab") as output:
        return subprocess.Popen(["java", "-jar", str(JAR)], env=env,
                                stdout=output, stderr=subprocess.STDOUT)


def ready(process):
    deadline = time.monotonic() + 60
    while time.monotonic() < deadline:
        assert process.poll() is None, "Server exited before readiness"
        try:
            with urllib.request.urlopen("http://127.0.0.1:17070/health/ready", timeout=2) as response:
                if response.status == 200:
                    return
        except OSError:
            time.sleep(.5)
    raise AssertionError("Server readiness timeout")


def stop(process):
    if process.poll() is not None:
        raise AssertionError("Server exited unexpectedly")
    process.send_signal(signal.SIGTERM)
    try:
        assert process.wait(timeout=45) in (0, 143, -15)
    except subprocess.TimeoutExpired:
        process.kill()
        process.wait(timeout=10)
        raise


def verify(api, fixtures):
    listed = json.loads(api.request("GET", "?limit=20"))
    assert {item["id"] for item in listed} == set(fixtures)
    for file_id, payload in fixtures.items():
        metadata = json.loads(api.request("GET", "/" + file_id + "/metadata"))
        assert metadata["id"] == file_id
        assert metadata["checksum"] == hashlib.sha256(payload).hexdigest()
        assert metadata["size"] == len(payload)
        assert api.request("GET", "/" + file_id) == payload


def verify_blobs(database, root, fixtures):
    rows = subprocess.check_output(
        ["psql", "-XAt", "-F", "|", "-v", "ON_ERROR_STOP=1",
         "-h", "127.0.0.1", "-U", "riddler", "-d", database,
         "-c", "SELECT file_id, blob_id FROM riddler_cas_reference ORDER BY file_id"],
        env=ENV, text=True, timeout=15).splitlines()
    mapping = dict(row.split("|") for row in rows)
    assert set(mapping) == set(fixtures), mapping
    by_payload = {}
    for file_id, payload in fixtures.items():
        blob = mapping[file_id]
        checksum = hashlib.sha256(payload).hexdigest()
        assert by_payload.setdefault(checksum, blob) == blob
        if REMOTE:
            bucket = db(database, root)["S3_BUCKET"]
            actual = aws("s3", "cp", f"s3://{bucket}/blobs/{blob}.blob", "-",
                         "--only-show-errors")
            assert actual == payload
        else:
            paths = list(root.rglob(blob + ".blob"))
            assert len(paths) == 1, (blob, paths)
            assert paths[0].read_bytes() == payload
    assert len(set(mapping.values())) == len(by_payload) == 2


def main():
    assert os.environ.get("GITHUB_ACTIONS") == "true", "Disposable CI only"
    assert os.environ.get("DB_URL") == "jdbc:postgresql://127.0.0.1:5432/riddler"
    RESULTS.mkdir(exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="riddler-restore-") as directory:
        work = Path(directory)
        source = work / "source"
        restored = work / "restored"
        source.mkdir()
        original_env = db("riddler", source)
        os.environ.update(original_env)
        api = import_module("verify-cas-dedup")
        restored_env = db("riddler_restore", restored)
        provider = "CasS3StorageProvider" if REMOTE else "CasStorageProvider"
        if REMOTE:
            for env in (original_env, restored_env):
                aws("s3api", "create-bucket", "--bucket", env["S3_BUCKET"])
        subprocess.run(["java", "-cp", str(JAR),
                        "dk.dc.riddler.composed." + provider, "initialize"],
                       env=original_env, check=True, timeout=60)
        process = None
        try:
            process = start(original_env, RESULTS / "source.log")
            ready(process)
            payload = bytes(range(256)) * 4096
            first, second = api.upload(payload), api.upload(payload)
            third = api.upload(payload + b"x")
            fixtures = {first: payload, second: payload, third: payload + b"x"}
            assert len(fixtures) == 3
            verify(api, fixtures)
            verify_blobs("riddler", source, fixtures)
            stop(process)
            process = None
            before = time.monotonic()
            command("pg_dump", "-h", "127.0.0.1", "-U", "riddler",
                    "-Fc", "-f", str(work / "db.dump"), "riddler")
            shutil.copytree(source, work / "backup")
            if REMOTE:
                aws("s3", "sync", f"s3://{original_env['S3_BUCKET']}/blobs/",
                    str(work / "objects"), "--only-show-errors")
                assert (work / "objects" / ".riddler-cas-namespace").is_file()
            backup_seconds = time.monotonic() - before
            before = time.monotonic()
            command("createdb", "-h", "127.0.0.1", "-U", "riddler", "riddler_restore")
            command("pg_restore", "-h", "127.0.0.1", "-U", "riddler",
                    "--exit-on-error", "-d", "riddler_restore", str(work / "db.dump"))
            shutil.copytree(work / "backup", restored)
            if REMOTE:
                aws("s3", "sync", str(work / "objects"),
                    f"s3://{restored_env['S3_BUCKET']}/blobs/", "--only-show-errors")
            restore_seconds = time.monotonic() - before
            process = start(restored_env, RESULTS / "restored.log")
            ready(process)
            verify(api, fixtures)
            verify_blobs("riddler_restore", restored, fixtures)
            api.request("DELETE", "/" + first, status=204)
            del fixtures[first]
            verify(api, fixtures)
            try:
                api.request("GET", "/" + first)
                raise AssertionError("Deleted file remained visible")
            except urllib.error.HTTPError as error:
                assert error.code == 404
            stop(process)
            process = None
            process = start(restored_env, RESULTS / "restarted.log")
            ready(process)
            verify(api, fixtures)
            verify_blobs("riddler_restore", restored, fixtures)
            # Crash after acknowledged mutations, without JVM shutdown hooks.
            process.kill()
            assert process.wait(timeout=10) == -signal.SIGKILL
            process = None
            before = time.monotonic()
            process = start(restored_env, RESULTS / "crash-recovery.log")
            ready(process)
            recovery_seconds = time.monotonic() - before
            verify(api, fixtures)
            verify_blobs("riddler_restore", restored, fixtures)
            try:
                api.request("GET", "/" + first)
                raise AssertionError("Deleted file resurrected after crash")
            except urllib.error.HTTPError as error:
                assert error.code == 404
            stop(process)
            process = None
            report = {"profile": "cas-s3" if REMOTE else "cas", "backup_seconds": backup_seconds, "restore_seconds": restore_seconds,
                      "restored_references": 3, "verified_after_restart": 2,
                      "crash_recovery_seconds": recovery_seconds, "verified_after_crash": 2}
            (RESULTS / "summary.json").write_text(json.dumps(report, indent=2))
            print(json.dumps(report))
        finally:
            if process is not None and process.poll() is None:
                process.kill()
                process.wait(timeout=10)


if __name__ == "__main__":
    main()
