#!/usr/bin/env python3
"""Две загрузки и загрузка против CRUD; запуск через check_import_concurrency.sh."""

import copy
import importlib.util
import json
import subprocess
import time
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path


ROOT = Path(__file__).resolve().parent
SPEC = importlib.util.spec_from_file_location("domain_http_checks",
                                           ROOT.parent / "domain" / "concurrent_rules.py")
HTTP = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(HTTP)


def totals(client):
    return {name: client.call("GET", name)[1]["total_items"]
            for name in ["workers", "coordinates", "organizations", "addresses", "persons", "locations"]}


def check_repeated_command(payload):
    client = HTTP.Client("_repeat")
    data = copy.deepcopy(payload)
    data[0]["organization"]["full_name"] = HTTP.PREFIX + " Repeat"
    before = totals(client)
    psql = ["psql", "-XqAt", "-v", "ON_ERROR_STOP=1"]

    def query(statement):
        return subprocess.check_output(psql + ["-c", statement], text=True, timeout=5).strip()

    def wait_for(statement):
        deadline = time.monotonic() + 10
        while time.monotonic() < deadline:
            result = query(statement)
            if result:
                return int(result)
            time.sleep(0.1)
        raise AssertionError("Timed out waiting for dispatch: " + statement)

    with ThreadPoolExecutor(max_workers=1) as pool:
        with subprocess.Popen(psql, stdin=subprocess.PIPE, stdout=subprocess.PIPE,
                              text=True) as lock:
            lock.stdin.write("BEGIN; LOCK TABLE workers IN SHARE MODE; SELECT 1;\n")
            lock.stdin.flush()
            assert lock.stdout.readline().strip() == "1"
            try:
                upload = pool.submit(client.call, "POST", "imports", data)
                operation = wait_for(
                    "SELECT s.operation_id FROM import_sources s "
                    "JOIN import_operations i ON i.id=s.operation_id "
                    "WHERE i.step='IMPORT_WORKERS' AND NOT s.dispatch_pending")
                query(f"UPDATE import_sources SET dispatch_pending=true WHERE operation_id={operation}")
                wait_for(f"SELECT operation_id FROM import_sources WHERE operation_id={operation} "
                         "AND NOT dispatch_pending")
            finally:
                lock.communicate("ROLLBACK;\n", timeout=5)
        status, result = upload.result(timeout=20)
    assert status == 201 and result["operation_id"] == operation, result
    assert result["added_count"] == 2 and totals(client)["workers"] == before["workers"] + 2
    assert query(f"SELECT count(*) FROM import_sources WHERE operation_id={operation}") == "0"
    with client.http.open(f"{HTTP.BASE}/imports/{operation}/file", timeout=5) as source:
        assert source.read() == json.dumps(data).encode()
    print("PASS: two JMS commands for one ID, two workers, original file and no temporary bytes")


def main():
    a, b = HTTP.Client("_import_a"), HTTP.Client("_import_b")
    payload = json.loads((ROOT / "files" / "success.json").read_text())
    result = HTTP.race(lambda: a.call("POST", "imports", payload),
                       lambda: b.call("POST", "imports", payload), [201, 409])
    assert totals(a) == {"workers": 2, "coordinates": 2, "organizations": 1,
                         "addresses": 2, "persons": 1, "locations": 3}
    for client, response in zip([a, b], result):
        history = client.call("GET", "imports")[1]
        assert history["total_items"] == 1, history
        entry = history["items"][0]
        if response[0] == 201:
            assert entry["status"] == "SUCCESS" and entry["added_count"] == 2, entry
        else:
            assert entry["status"] == "FAILED" and entry["added_count"] is None, entry
            assert response[1]["record"] == 1, response
    print("PASS: two imports, one complete file committed and separate owner histories")

    before = totals(a)
    data = copy.deepcopy(payload)
    data[0]["organization"] = None
    data[1]["organization"] = HTTP.org(HTTP.PREFIX + ' «Mixed Import»')
    result = HTTP.race(lambda: a.call("POST", "imports", data),
                       lambda: b.call("POST", "organizations",
                                      HTTP.org(HTTP.PREFIX.upper() + ' "mixed import"')), [201, 409])
    imported = int(result[0][0] == 201)
    after = totals(a)
    assert after["organizations"] == before["organizations"] + 1
    assert after["addresses"] == before["addresses"] + 2
    for name in ["workers", "coordinates"]:
        assert after[name] == before[name] + 2 * imported, after
    for name in ["persons", "locations"]:
        assert after[name] == before[name] + imported, after
    entry = a.call("GET", "imports?sort_order=desc")[1]["items"][0]
    if imported:
        assert entry["status"] == "SUCCESS" and entry["added_count"] == 2, entry
    else:
        assert entry["status"] == "FAILED" and entry["added_count"] is None, entry
        assert result[0][1]["record"] == 2, result
    print("PASS: import versus ordinary create, including rollback before conflicting second record")
    check_repeated_command(payload)


if __name__ == "__main__":
    main()
