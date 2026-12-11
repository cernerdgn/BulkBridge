#!/usr/bin/env python3
"""Exercise the real Compose API, stream upload, sample JVM heap and verify PostgreSQL counts.

No credentials, raw customers or national IDs are printed. Run from the repository root.
"""
import argparse
from contextlib import closing
import base64
import datetime
import http.client
import hashlib
import json
import os
import platform
import re
import subprocess
import threading
import time
import uuid
from pathlib import Path
from urllib.parse import urlparse
from zoneinfo import ZoneInfo


def local_environment():
    values = {}
    path = Path(".env")
    if path.exists():
        for line in path.read_text().splitlines():
            if line.strip() and not line.lstrip().startswith("#") and "=" in line:
                key, value = line.split("=", 1)
                values[key.strip()] = value.strip()
    return {**values, **os.environ}


class Api:
    def __init__(self, url, environment):
        self.url = urlparse(url)
        raw = environment.get("AUTH_USER", "admin") + ":" + environment["AUTH_PASSWORD"]
        self.auth = "Basic " + base64.b64encode(raw.encode()).decode()

    def connection(self):
        cls = http.client.HTTPSConnection if self.url.scheme == "https" else http.client.HTTPConnection
        return cls(self.url.hostname, self.url.port, timeout=120)

    def get(self, path):
        with closing(self.connection()) as connection:
            connection.request("GET", path, headers={"Authorization": self.auth})
            response = connection.getresponse()
            data = response.read()
            if response.status != 200:
                raise RuntimeError(f"GET returned HTTP {response.status}")
            return json.loads(data)

    def upload(self, path):
        boundary = "BulkBridge" + uuid.uuid4().hex
        prefix = (f'--{boundary}\r\nContent-Disposition: form-data; name="file"; filename="{path.name}"\r\n'
                  'Content-Type: text/csv\r\n\r\n').encode()
        suffix = f"\r\n--{boundary}--\r\n".encode()
        with closing(self.connection()) as connection:
            connection.putrequest("POST", "/api/v1/imports")
            connection.putheader("Authorization", self.auth)
            connection.putheader("X-Requested-With", "BulkBridge")
            connection.putheader("Content-Type", f"multipart/form-data; boundary={boundary}")
            connection.putheader("Content-Length", len(prefix) + path.stat().st_size + len(suffix))
            connection.endheaders()
            connection.send(prefix)
            with path.open("rb") as source:
                while block := source.read(64 * 1024):
                    connection.send(block)
            connection.send(suffix)
            response = connection.getresponse()
            data = response.read()
            if response.status != 202:
                raise RuntimeError(f"Upload returned HTTP {response.status}")
            return json.loads(data)

    def export_line_count(self, job_id):
        with closing(self.connection()) as connection:
            connection.request("GET", f"/api/v1/imports/{job_id}/errors/export", headers={"Authorization": self.auth})
            response = connection.getresponse()
            if response.status != 200:
                raise RuntimeError(f"CSV export returned HTTP {response.status}")
            return sum(1 for _ in response)


def command(args):
    return subprocess.run(args, check=True, capture_output=True, text=True, timeout=30).stdout.strip()


def database(sql):
    return command(["docker", "compose", "exec", "-T", "postgres", "sh", "-c",
                    'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -v ON_ERROR_STOP=1 -At -c "$1"', "sh", sql])


def sample_heap():
    output = command(["docker", "compose", "exec", "-T", "app", "jcmd", "1", "GC.heap_info"])
    match = re.search(r"garbage-first heap\s+total (\d+)K, used (\d+)K", output)
    if match:
        return {"monotonic_seconds": time.monotonic(), "committed_bytes": int(match[1]) * 1024,
                "used_bytes": int(match[2]) * 1024, "collector": "G1"}
    generations = re.findall(r"(?:def new generation|tenured generation)\s+total (\d+)K, used (\d+)K", output)
    if len(generations) == 2:
        return {"monotonic_seconds": time.monotonic(),
                "committed_bytes": sum(int(total) for total, _ in generations) * 1024,
                "used_bytes": sum(int(used) for _, used in generations) * 1024, "collector": "Serial"}
    raise RuntimeError("Unsupported JVM heap output; no heap number will be estimated")


def run(file, output, url):
    expected = json.loads(file.with_suffix(".expected.json").read_text())
    hasher = hashlib.sha256()
    with file.open("rb") as source:
        while block := source.read(64 * 1024):
            hasher.update(block)
    if hasher.hexdigest() != expected["sha256"]:
        raise ValueError("CSV does not match its expected-results SHA-256")
    api = Api(url, local_environment())
    api.get("/actuator/health")
    baseline = sample_heap()
    samples = [baseline]
    sampling_errors = []
    stopped = threading.Event()

    def monitor():
        while not stopped.wait(0.5):
            try:
                samples.append(sample_heap())
            except Exception as error:
                sampling_errors.append(type(error).__name__)

    monitor_thread = threading.Thread(target=monitor, daemon=True)
    monitor_thread.start()
    started = time.monotonic()
    try:
        accepted = api.upload(file)
        upload_seconds = time.monotonic() - started
        job_id = str(uuid.UUID(accepted["id"]))
        print(f"Accepted job {job_id}; waiting for committed result", flush=True)
        deadline = started + 3600
        while True:
            job = api.get("/api/v1/imports/" + job_id)
            if job["status"] not in ("PENDING", "PROCESSING"):
                break
            if time.monotonic() > deadline:
                raise TimeoutError("Import did not finish in one hour")
            time.sleep(1)
        wall_seconds = time.monotonic() - started
    finally:
        stopped.set()
        monitor_thread.join(timeout=35)

    actual = {"rows": job["processedCount"], "success": job["successCount"],
              "error": job["errorCount"], "duplicate": job["duplicateCount"]}
    for key, value in actual.items():
        if value != expected[key]:
            raise AssertionError(f"{key}: expected {expected[key]}, got {value}; job {job_id}")
    if job["status"] != "PARTIALLY_COMPLETED" or job["totalCount"] != expected["rows"]:
        raise AssertionError("Unexpected job completion state")
    counts = database(f"""SELECT
        (SELECT count(*) FROM customers WHERE import_job_id = '{job_id}'),
        (SELECT count(*) FROM import_errors WHERE import_job_id = '{job_id}' AND error_type = 'VALIDATION'),
        (SELECT count(*) FROM import_errors WHERE import_job_id = '{job_id}' AND error_type = 'DUPLICATE')""")
    db_success, db_error, db_duplicate = map(int, counts.split("|"))
    if (db_success, db_error, db_duplicate) != (expected["success"], expected["error"], expected["duplicate"]):
        raise AssertionError("Database row counts disagree with job counters")
    export_lines = api.export_line_count(job_id)
    if export_lines != expected["error"] + expected["duplicate"] + 1:
        raise AssertionError("Streaming CSV report count does not match the database")
    report = {"measured_at": datetime.datetime.now(ZoneInfo("Europe/Istanbul")).isoformat(),
              "file": str(file), "file_bytes": file.stat().st_size, "sha256": expected["sha256"],
              "job_id": job_id, "status": job["status"], "counts": actual,
              "database_counts": {"customers": db_success, "validation_errors": db_error, "duplicates": db_duplicate},
              "export_lines_including_header": export_lines,
              "upload_seconds": round(upload_seconds, 3), "wall_seconds_including_upload_and_polling": round(wall_seconds, 3),
              "processing_seconds": job["durationSeconds"],
              "records_per_second": round(expected["rows"] / job["durationSeconds"], 2),
              "heap": {"baseline_used_bytes": baseline["used_bytes"],
                       "collector": baseline["collector"],
                       "sampled_peak_used_bytes": max(sample["used_bytes"] for sample in samples),
                       "sampled_peak_committed_bytes": max(sample["committed_bytes"] for sample in samples),
                       "sample_count": len(samples), "sample_delay_seconds": 0.5,
                       "method": "jcmd 1 GC.heap_info inside app container; no forced GC; sampled peak, not exact peak",
                       "sampling_errors": sampling_errors},
              "host": platform.platform(),
              "docker_cpu_and_memory_bytes": command(["docker", "info", "--format", "{{.NCPU}} {{.MemTotal}}"]),
              "java_flags": command(["docker", "compose", "exec", "-T", "app", "jcmd", "1", "VM.flags"]),
              "settings": {"chunk_size": int(local_environment().get("IMPORT_CHUNK_SIZE", "1000")),
                           "core_workers": int(local_environment().get("IMPORT_CORE_POOL_SIZE", "2")),
                           "max_workers": int(local_environment().get("IMPORT_MAX_POOL_SIZE", "4")),
                           "queue_capacity": int(local_environment().get("IMPORT_QUEUE_CAPACITY", "10")),
                           "hikari_pool": int(local_environment().get("DB_POOL_SIZE", "10")),
                           "concurrent_files_in_this_run": 1}}
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_text(json.dumps(report, indent=2) + "\n")
    database("ANALYZE import_jobs; ANALYZE import_errors; ANALYZE customers;")
    plan = database(f"""EXPLAIN (ANALYZE, BUFFERS)
        SELECT id, row_number, error_type, error_code, error_message FROM import_errors
        WHERE import_job_id = '{job_id}' AND id > 0 ORDER BY id LIMIT 100;""")
    output.with_suffix(".explain.txt").write_text(plan + "\n")
    print(json.dumps(report, indent=2))


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("file", type=Path)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--url", default="http://localhost:8080")
    arguments = parser.parse_args()
    run(arguments.file, arguments.output, arguments.url)
