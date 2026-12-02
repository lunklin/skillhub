"""Bounded, durable sender for one authorized synthetic pilot on loopback TLS."""

from __future__ import annotations

from collections import Counter
from dataclasses import dataclass
from datetime import datetime
from email.utils import parsedate_to_datetime
from hashlib import sha256
from hmac import compare_digest
from http.client import HTTPSConnection, HTTPException
import json
import os
from pathlib import Path
import re
import sqlite3
import ssl
import stat
import time
from urllib.parse import urlsplit
from uuid import UUID


INGEST = "/api/v1/governance/runs/events"
SYNTHETIC_NAME = re.compile(r"t05-[a-z0-9-]{1,63}\Z")
FINGERPRINT = re.compile(r"sha256:[0-9a-f]{64}\Z")
UTC_TIME = re.compile(r"[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}(?:\.[0-9]{1,6})?(?:\+00:00|Z)\Z")
EVENT_FIELDS = {"schemaVersion", "eventId", "runId", "sequence", "eventType", "occurredAt", "adapterVersion",
                "versionRef", "namespace", "resolvedVersion", "evidence"}
OPTIONAL_FIELDS = {"rootRunId", "parentRunId", "packageFingerprint"}
OUTCOMES = {"started", "succeeded", "failed", "cancelled"}


def private_file(path: Path) -> Path:
    info = path.lstat()
    if not stat.S_ISREG(info.st_mode) or info.st_mode & 0o077 or info.st_uid != os.getuid():
        raise ValueError("expected an owner-only regular file")
    return path


def canonical(value) -> str:
    return json.dumps(value, separators=(",", ":"), sort_keys=True, allow_nan=False)


def uuid_text(value):
    if not isinstance(value, str) or str(UUID(value)) != value:
        raise ValueError("expected canonical UUID")
    return value


def validate(event, namespace, registry):
    if not isinstance(event, dict) or not EVENT_FIELDS <= event.keys() <= EVENT_FIELDS | OPTIONAL_FIELDS:
        raise ValueError("unsupported pilot event fields")
    if type(event["schemaVersion"]) is not int or event["schemaVersion"] != 1 or event["namespace"] != namespace:
        raise ValueError("invalid pilot event scope")
    run = uuid_text(event["runId"])
    uuid_text(event["eventId"])
    if ("rootRunId" in event) != ("parentRunId" in event):
        raise ValueError("incomplete ancestry")
    if "rootRunId" in event and run in (uuid_text(event["rootRunId"]), uuid_text(event["parentRunId"])):
        raise ValueError("self-linked Run")
    event_type = event["eventType"]
    if not isinstance(event_type, str) or event_type not in OUTCOMES or type(event["sequence"]) is not int or event["sequence"] != (1 if event_type == "started" else 2):
        raise ValueError("invalid fixed-sample event ordering")
    if event["adapterVersion"] != "t05-pilot-1" or event["evidence"] != "runtime_observed":
        raise ValueError("unrecognized pilot observer")
    timestamp = event["occurredAt"]
    if not isinstance(timestamp, str) or not UTC_TIME.fullmatch(timestamp):
        raise ValueError("expected a UTC observation time")
    datetime.fromisoformat(timestamp.replace("Z", "+00:00"))
    if not isinstance(event["resolvedVersion"], str) or not re.fullmatch(r"[0-9]{1,8}\.[0-9]{1,8}\.[0-9]{1,8}", event["resolvedVersion"]):
        raise ValueError("invalid synthetic version")

    ref = event["versionRef"]
    if not isinstance(ref, dict) or set(ref) != {"assetRef", "immutableVersionId"}:
        raise ValueError("invalid version reference")
    asset = ref["assetRef"]
    if not isinstance(asset, dict) or set(asset) != {"assetType", "stableId", "registryId"}:
        raise ValueError("invalid asset reference")
    if asset["assetType"] not in ("workflow", "skill") or asset["registryId"] != registry:
        raise ValueError("reference is outside the pilot")
    for value in (asset["stableId"], ref["immutableVersionId"]):
        # This fixture uses numeric native IDs and UUIDs for descriptors.
        if asset["assetType"] == "workflow":
            uuid_text(value)
        elif not isinstance(value, str) or not re.fullmatch(r"[1-9][0-9]{0,18}", value):
            raise ValueError("invalid native catalog ID")
    if "packageFingerprint" in event and (not isinstance(event["packageFingerprint"], str)
                                         or not FINGERPRINT.fullmatch(event["packageFingerprint"])):
        raise ValueError("invalid package fingerprint")
    return canonical(event)


def pilot_origin(origin):
    parsed = urlsplit(origin)
    if parsed.hostname != "127.0.0.1" or parsed.port is None or origin != f"https://127.0.0.1:{parsed.port}":
        raise ValueError("pilot destination must be the explicitly approved loopback TLS origin")
    return parsed.port


@dataclass(frozen=True)
class Reply:
    status: int
    body: object
    retry_after: str | None = None


class TlsSender:
    def __init__(self, origin, ca_file, token_file, *, credential_fingerprint, timeout=3):
        self.origin = origin
        self.port = pilot_origin(origin)
        self.token = private_file(token_file).read_text().strip()
        if not re.fullmatch(r"shg_[A-Za-z0-9_-]{43}", self.token):
            raise ValueError("expected a dedicated source credential")
        actual = "sha256:" + sha256(self.token.encode()).hexdigest()
        if not compare_digest(actual, credential_fingerprint):
            raise ValueError("credential differs from the approved source credential")
        self.tls = ssl.create_default_context(cafile=str(ca_file))
        self.timeout = timeout

    def __call__(self, payload):
        client = HTTPSConnection("127.0.0.1", self.port, context=self.tls, timeout=self.timeout)
        try:
            client.request("POST", INGEST, payload.encode(), {
                "Content-Type": "application/json", "Authorization": "Bearer " + self.token,
            })
            response = client.getresponse()
            raw = response.read(32_769)
            body = None
            if len(raw) <= 32_768:
                try:
                    body = json.loads(raw)
                except (ValueError, UnicodeError):
                    pass
            return Reply(response.status, body, response.getheader("Retry-After"))
        finally:
            client.close()


def retry_delay(attempts, header, now):
    wait = min(2 ** min(attempts, 6), 60)
    if header:
        try:
            requested = int(header) if header.isascii() and header.isdecimal() else parsedate_to_datetime(header).timestamp() - now
            wait = max(wait, requested)
        except (ValueError, TypeError, OverflowError):
            pass
    return wait


def matched_receipt(reply, event, source):
    envelope = reply.body
    if not isinstance(envelope, dict) or envelope.get("code") != 0:
        return None
    receipt = envelope.get("data")
    if not isinstance(receipt, dict) or set(receipt) != {"schemaVersion", "receiptId", "sourceId", "eventId", "runId", "sequence", "receivedAt"}:
        return None
    if any(receipt.get(key) != event[key] for key in ("schemaVersion", "eventId", "runId", "sequence")):
        return None
    if receipt.get("sourceId") != source or type(receipt.get("sequence")) is not int or type(receipt.get("schemaVersion")) is not int:
        return None
    try:
        uuid_text(receipt["receiptId"])
        received = datetime.fromisoformat(receipt["receivedAt"].replace("Z", "+00:00"))
        if received.tzinfo is None:
            return None
    except (TypeError, ValueError, AttributeError):
        return None
    return canonical(receipt)


class Outbox:
    def __init__(self, path, *, origin, registry, namespace, source, credential_fingerprint, capacity=64, ttl=3600):
        pilot_origin(origin)
        if not all(SYNTHETIC_NAME.fullmatch(value) for value in (registry, namespace, source)):
            raise ValueError("only the synthetic pilot scope is supported")
        if not isinstance(credential_fingerprint, str) or not FINGERPRINT.fullmatch(credential_fingerprint):
            raise ValueError("expected the approved credential SHA-256 fingerprint")
        if not 1 <= capacity <= 256 or not 1 <= ttl <= 86_400:
            raise ValueError("invalid pilot capacity or TTL")
        directory = path.parent.lstat()
        if not stat.S_ISDIR(directory.st_mode) or directory.st_mode & 0o077 or directory.st_uid != os.getuid():
            raise ValueError("outbox must be in an owner-only directory")
        fd = os.open(path, os.O_CREAT | os.O_WRONLY | os.O_NOFOLLOW, 0o600)
        os.close(fd)
        private_file(path)
        self.conn = sqlite3.connect(path, timeout=10)
        self.registry, self.namespace, self.source = registry, namespace, source
        self.origin, self.capacity, self.ttl = origin, capacity, ttl
        self.credential_fingerprint = credential_fingerprint
        try:
            self.conn.execute("PRAGMA synchronous=FULL")
            self.conn.executescript("""
              CREATE TABLE IF NOT EXISTS settings (id INTEGER PRIMARY KEY CHECK (id = 1), binding TEXT NOT NULL, paused INTEGER NOT NULL);
              CREATE TABLE IF NOT EXISTS observation (id INTEGER PRIMARY KEY CHECK (id = 1));
              CREATE TABLE IF NOT EXISTS events (
                event_id TEXT PRIMARY KEY, hash TEXT NOT NULL, payload TEXT, receipt TEXT,
                state TEXT NOT NULL, expires REAL NOT NULL, attempts INTEGER NOT NULL DEFAULT 0,
                due REAL NOT NULL, reason TEXT);
            """)
            binding = canonical([origin, registry, namespace, source, credential_fingerprint, capacity, ttl])
            with self.conn:
                self.conn.execute("INSERT OR IGNORE INTO settings VALUES(1,?,0)", (binding,))
                if self.conn.execute("SELECT binding FROM settings WHERE id=1").fetchone()[0] != binding:
                    raise ValueError("outbox belongs to a different destination, source, credential or retention policy")
        except BaseException:
            self.conn.close()
            raise

    def __enter__(self):
        return self

    def __exit__(self, *_):
        self.conn.close()

    def claim_observation(self):
        with self.conn:
            claimed = self.conn.execute("""INSERT OR IGNORE INTO observation
                SELECT 1 WHERE NOT EXISTS (SELECT 1 FROM events)""").rowcount
            if claimed != 1:
                raise ValueError("live trial requires an unused empty outbox")

    def enqueue(self, events, now=None):
        now = time.time() if now is None else now
        with self.conn:
            self.conn.execute("BEGIN IMMEDIATE")
            for event in events:
                payload = validate(event, self.namespace, self.registry)
                key = event["eventId"]
                fingerprint = sha256(payload.encode()).hexdigest()
                prior = self.conn.execute("SELECT hash FROM events WHERE event_id=?", (key,)).fetchone()
                if prior is not None:
                    if prior[0] != fingerprint:
                        raise ValueError("event ID conflicts with a previously admitted event")
                    continue
                if self.conn.execute("SELECT COUNT(*) FROM events").fetchone()[0] >= self.capacity:
                    raise OverflowError("pilot outbox capacity reached")
                self.conn.execute("""INSERT INTO events(event_id,hash,payload,state,expires,due)
                      VALUES(?,?,?,'pending',?,?)""", (key, fingerprint, payload, now + self.ttl, now))

    def drain(self, send, now=None):
        if send.origin != self.origin:
            raise ValueError("sender destination differs from the outbox binding")
        confirmed = 0
        while True:
            current = time.time() if now is None else now
            with self.conn:
                self.conn.execute("BEGIN IMMEDIATE")
                self.conn.execute("UPDATE events SET state='expired',reason='ttl' WHERE state='pending' AND expires<=?", (current,))
                if self.conn.execute("SELECT paused FROM settings WHERE id=1").fetchone()[0]:
                    return {"confirmed": confirmed, "stop": "paused"}
                row = self.conn.execute("""SELECT event_id,payload,attempts,expires FROM events WHERE state='pending' AND due<=?
                       ORDER BY rowid LIMIT 1""", (current,)).fetchone()
                if row is None:
                    return {"confirmed": confirmed, "stop": "idle"}
                key, payload, attempts, expires = row
                try:
                    reply = send(payload)
                except (OSError, HTTPException):
                    reply = Reply(0, None)
                code = reply.body.get("errorCode") if isinstance(reply.body, dict) else None
                receipt = matched_receipt(reply, json.loads(payload), self.source) if reply.status == 200 else None
                if receipt:
                    self.conn.execute("UPDATE events SET state='confirmed',payload=NULL,receipt=?,reason=NULL WHERE event_id=?", (receipt, key))
                    confirmed += 1
                elif reply.status in (401, 403) or code in ("SOURCE_DISABLED", "INGEST_DISABLED"):
                    self.conn.execute("UPDATE settings SET paused=1 WHERE id=1")
                    return {"confirmed": confirmed, "stop": "denied", "http": reply.status}
                elif reply.status in (0, 200, 429) or reply.status >= 500:
                    due = min(expires, current + retry_delay(attempts + 1, reply.retry_after, current))
                    self.conn.execute("UPDATE events SET attempts=attempts+1,due=?,reason=? WHERE event_id=?",
                                      (due, "delivery-uncertain", key))
                    return {"confirmed": confirmed, "stop": "deferred", "http": reply.status}
                else:
                    self.conn.execute("UPDATE events SET state='rejected',reason=? WHERE event_id=?",
                                      (f"http-{reply.status}", key))

    def status(self):
        counts = Counter(dict(self.conn.execute("SELECT state,COUNT(*) FROM events GROUP BY state")))
        return {"events": dict(counts), "paused": bool(self.conn.execute("SELECT paused FROM settings WHERE id=1").fetchone()[0])}

    def receipts(self):
        return [json.loads(row[0]) for row in self.conn.execute("SELECT receipt FROM events WHERE state='confirmed' ORDER BY rowid")]
