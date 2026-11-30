"""Synthetic receipt/outage fixture. Not a Hub event endpoint or a production outbox."""
import hashlib
from http.server import BaseHTTPRequestHandler, HTTPServer
import http.client
import json
import os
from pathlib import Path
import select
import shutil
import signal
import socket
import sqlite3
import subprocess
import sys
import tempfile
import threading
import uuid

from observer import NODES, ROOT, binding, digest, invoke


def interrupt_observer(tmp):
    # A separately pinned, blocking classifier fixture makes interruption reproducible.
    # Its FIFO signals from inside the actual child after the observer has fsynced start.
    work = tmp / "interruption"
    work.mkdir()
    shutil.copyfile(ROOT / "observer.py", work / "observer.py")
    for node in NODES:
        shutil.copytree(ROOT / node, work / node)
    (work / "classifier/step.py").write_text(
        "from pathlib import Path\nimport signal\n"
        "with (Path(__file__).resolve().parents[1] / 'ready').open('w') as ready:\n"
        "    ready.write('running\\n')\nsignal.pause()\n")
    gate = work / "ready"
    os.mkfifo(gate, 0o600)
    fd = os.open(gate, os.O_RDONLY | os.O_NONBLOCK)
    journal = work / "interrupted.jsonl"
    proc = subprocess.Popen([sys.executable, "-B", "-c",
        "from observer import *\ninvoke('sample-ok', Path('interrupted.jsonl'), "
        "{n:digest(n) for n in NODES}, binding(str(uuid.uuid4())))"],
        cwd=work, start_new_session=True, stdin=subprocess.DEVNULL)
    try:
        assert select.select([fd], [], [], 4)[0] and os.read(fd, 32) == b"running\n"
    finally:
        os.close(fd)
        if proc.poll() is None:
            os.killpg(proc.pid, signal.SIGTERM)
        proc.wait(timeout=4)
    rows = [json.loads(l) for l in journal.read_text().splitlines()]
    assert proc.returncode == -signal.SIGTERM
    assert [(r["asset"], r["state"]) for r in rows] == [
        ("workflow", "started"), ("entry", "started"), ("classifier", "started")]
    assert rows[2]["parent"] == rows[1]["run"] and rows[1]["parent"] == rows[0]["run"]
    return {"observedNodes": len({r["run"] for r in rows}), "terminalEvents": 0,
            "fixtureInterruptionExit": proc.returncode, "recordedEvents": rows}


def main(out):
    if not __debug__ or out.exists():
        raise ValueError("Assertions and a fresh result path required")
    checks = {}
    with tempfile.TemporaryDirectory(prefix="w1-receipts-") as tmp:
        tmp = Path(tmp)
        journal = tmp / "events"
        pins = {n: digest(n) for n in NODES}
        # Test fixtures have no integration with any real download/installation counter.
        for operation in ("copy", "read", "self-report"):
            if operation == "copy":
                (tmp / "download.md").write_bytes((ROOT / "entry/SKILL.md").read_bytes())
            elif operation == "read":
                (tmp / "download.md").read_text()
            else:
                (tmp / "claim.txt").write_text("synthetic claim of completion")
            assert not journal.exists()
        try:
            invoke("sample-ok", journal, {**pins, "entry": "0" * 64}, binding(str(uuid.uuid4())))
        except ValueError:
            assert not journal.exists()
        else:
            raise AssertionError("unpinned execution accepted")
        checks["downloadReadSelfReportAndWrongRevision"] = "zero boundary events"

        class Receiver(BaseHTTPRequestHandler):
            def log_message(self, *_):
                pass

            def do_POST(self):
                if self.path != "/fixture/receipts":
                    self.send_error(404)
                    return
                body = self.rfile.read(int(self.headers["Content-Length"]))
                record = json.loads(body)
                digest_ = hashlib.sha256(body).hexdigest()
                with sqlite3.connect(tmp / "receipts.sqlite") as db:
                    old = db.execute("SELECT digest FROM inbox WHERE id=?", (record["id"],)).fetchone()
                    seq = db.execute("SELECT id FROM inbox WHERE seq=?", (record["seq"],)).fetchone()
                    if old:
                        code = 200 if old[0] == digest_ else 409
                    elif seq:
                        code = 409
                    else:
                        db.execute("INSERT INTO inbox VALUES(?,?,?,?)",
                                   (record["id"], record["seq"], record["state"], digest_))
                        code = 201
                self.send_response(code)
                self.end_headers()
                self.wfile.write(json.dumps({"id": record["id"], "status": code}).encode())

        with sqlite3.connect(tmp / "receipts.sqlite") as db:
            db.execute("CREATE TABLE inbox(id TEXT PRIMARY KEY, seq INTEGER UNIQUE, state TEXT, digest TEXT)")
        with sqlite3.connect(tmp / "queue.sqlite") as db:
            db.execute("CREATE TABLE outbox(id TEXT PRIMARY KEY, body TEXT)")
            db.execute("""CREATE TRIGGER limit_rows BEFORE INSERT ON outbox
                          WHEN (SELECT COUNT(*) FROM outbox)>=2
                          BEGIN SELECT RAISE(ABORT, 'fixture queue full'); END""")
            for eid, seq, state in (("start", 1, "started"), ("end", 2, "failed")):
                body = json.dumps({"id": eid, "seq": seq, "state": state}, sort_keys=True)
                db.execute("INSERT INTO outbox VALUES(?,?)", (eid, body))
            try:
                db.execute("INSERT INTO outbox VALUES('excess','{}')")
            except sqlite3.IntegrityError as exc:
                assert str(exc) == "fixture queue full"
                checks["boundedQueue"] = "third row rejected visibly; no oldest-row eviction"
            else:
                raise AssertionError("queue overflow accepted")
        def send(port, body):
            conn = http.client.HTTPConnection("127.0.0.1", port, timeout=2)
            try:
                conn.request("POST", "/fixture/receipts", body)
                response = conn.getresponse()
                receipt = json.loads(response.read())
                assert receipt["id"] == json.loads(body)["id"] and receipt["status"] == response.status
                return response.status
            finally:
                conn.close()

        # A bound but non-listening loopback port cannot deliver either event.
        with socket.socket() as unavailable:
            unavailable.bind(("127.0.0.1", 0))
            with sqlite3.connect(tmp / "queue.sqlite") as db:
                first = db.execute("SELECT body FROM outbox WHERE id='start'").fetchone()[0]
                try:
                    send(unavailable.getsockname()[1], first)
                except (ConnectionRefusedError, socket.timeout) as exc:
                    outage = type(exc).__name__
                else:
                    raise AssertionError("expected connection refusal")
        server = HTTPServer(("127.0.0.1", 0), Receiver)
        th = threading.Thread(target=server.serve_forever, daemon=True)
        th.start()
        try:
            with sqlite3.connect(tmp / "queue.sqlite") as db:
                queued = db.execute("SELECT id,body FROM outbox ORDER BY id").fetchall()
                assert [x[0] for x in queued] == ["end", "start"]
                checks["transportOutage"] = {"networkError": outage, "retainedOnReopen": len(queued)}
                for eid, body in queued:
                    assert send(server.server_port, body) == 201
                    assert send(server.server_port, body) == 200  # simulate lost first receipt
                    conflict = dict(json.loads(body), state="cancelled")
                    assert send(server.server_port, json.dumps(conflict)) == 409
                    db.execute("DELETE FROM outbox WHERE id=?", (eid,))
                assert not db.execute("SELECT * FROM outbox").fetchall()
            with sqlite3.connect(tmp / "receipts.sqlite") as db:
                assert db.execute("SELECT state FROM inbox ORDER BY seq").fetchall() == [("started",), ("failed",)]
            assert send(server.server_port, json.dumps({"id": "another", "seq": 2, "state": "failed"})) == 409
            checks["receipts"] = "terminal first; duplicate 200, conflicting ID/sequence 409; two rows; queue drained"
        finally:
            server.shutdown()
            server.server_close()
            th.join()
        checks["partialTrace"] = interrupt_observer(tmp)
    out.write_text(json.dumps({"kind": "synthetic-fixture", "checks": checks}, indent=2) + "\n")


if __name__ == "__main__":
    main(Path(sys.argv[1]))
