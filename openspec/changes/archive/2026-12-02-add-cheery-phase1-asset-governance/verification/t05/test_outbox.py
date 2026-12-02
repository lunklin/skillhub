from hashlib import sha256
import json
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from uuid import uuid4

from outbox import Outbox, Reply, TlsSender


ORIGIN = "https://127.0.0.1:44321"
SOURCE = "t05-test-source"
NOW = 100
TOKEN = "shg_" + "A" * 43
CREDENTIAL = "sha256:" + sha256(TOKEN.encode()).hexdigest()


def event():
    return {"schemaVersion": 1, "eventId": str(uuid4()), "runId": str(uuid4()), "sequence": 1,
            "eventType": "started", "occurredAt": "2026-12-02T00:00:00Z", "adapterVersion": "t05-pilot-1",
            "versionRef": {"assetRef": {"registryId": "t05-test", "assetType": "skill", "stableId": "1"},
                           "immutableVersionId": "2"},
            "namespace": "t05-test", "resolvedVersion": "1.0.0", "evidence": "runtime_observed"}


def reply_for(item, receipt_id, source_id=SOURCE):
    return Reply(200, {"code": 0, "data": {**{k: item[k] for k in ("schemaVersion", "eventId", "runId", "sequence")},
                                         "sourceId": source_id, "receiptId": receipt_id, "receivedAt": "2026-12-02T00:00:00Z"}})


class Sender:
    origin = ORIGIN

    def __init__(self, response):
        self.response = response
        self.events = []

    def __call__(self, payload):
        self.events.append(json.loads(payload))
        return self.response


class TestOutbox(unittest.TestCase):
    def setUp(self):
        directory = TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.path = Path(directory.name) / "outbox.sqlite"

    def open(self, **options):
        settings = {"origin": ORIGIN, "registry": "t05-test", "namespace": "t05-test", "source": SOURCE,
                    "credential_fingerprint": CREDENTIAL}
        return Outbox(self.path, **(settings | options))

    def test_mismatched_receipt_keeps_entry_and_a_restart_reuses_its_id(self):
        original = event()
        receipt_id = str(uuid4())
        wrong = Sender(reply_for(original, receipt_id, "t05-other"))
        correct = Sender(reply_for(original, receipt_id))
        with self.open() as sender:
            sender.enqueue([original], NOW)
            self.assertEqual(sender.drain(wrong, NOW)["stop"], "deferred")
            self.assertEqual(sender.status()["events"], {"pending": 1})
            self.assertEqual(sender.drain(correct, NOW + 1)["confirmed"], 0)
        with self.open() as sender:
            self.assertEqual(sender.drain(correct, NOW + 2)["confirmed"], 1)
            self.assertEqual(correct.events, [original])
            self.assertEqual(sender.receipts()[0]["receiptId"], receipt_id)
            sender.enqueue([original], NOW + 3)
            self.assertEqual(sender.drain(correct, NOW + 3)["confirmed"], 0)

    def test_failed_batch_does_not_consume_capacity_and_expired_item_never_sends(self):
        original = event()
        with self.open(capacity=1, ttl=2) as sender:
            with self.assertRaises(OverflowError):
                sender.enqueue([original, event()], NOW)
            self.assertEqual(sender.status()["events"], {})
            with self.assertRaises(ValueError):
                sender.enqueue([{**original, "rawInput": "synthetic-not-allowed"}], NOW)
            sender.enqueue([original], NOW)
            transport = Sender(reply_for(original, str(uuid4())))
            self.assertEqual(sender.drain(transport, NOW + 2)["confirmed"], 0)
            self.assertEqual(transport.events, [])
            self.assertEqual(sender.status()["events"], {"expired": 1})

    def test_source_denial_stops_remaining_sends_until_outbox_is_replaced(self):
        denied = Sender(Reply(401, None))
        with self.open() as sender:
            sender.enqueue([event(), event()], NOW)
            self.assertEqual(sender.drain(denied, NOW)["stop"], "denied")
        with self.open() as sender:
            self.assertEqual(sender.drain(denied, NOW + 1)["stop"], "paused")
            self.assertEqual(sender.status(), {"events": {"pending": 2}, "paused": True})
        self.assertEqual(len(denied.events), 1)

    def test_reopening_against_a_different_destination_is_rejected(self):
        with self.open():
            pass
        with self.assertRaises(ValueError):
            self.open(origin="https://127.0.0.1:44322")

    def test_credential_binding_cannot_be_changed_and_mismatch_precedes_tls(self):
        wrong_token = "shg_" + "B" * 43
        path = self.path.with_name("wrong-token")
        path.touch(mode=0o600)
        path.write_text(wrong_token)
        with self.open():
            pass
        with self.assertRaisesRegex(ValueError, "different .*credential"):
            self.open(credential_fingerprint="sha256:" + sha256(wrong_token.encode()).hexdigest())
        with self.assertRaisesRegex(ValueError, "differs from the approved source credential"):
            TlsSender(ORIGIN, self.path.with_name("nonexistent-ca"), path, credential_fingerprint=CREDENTIAL)

    def test_only_one_observation_can_be_claimed_even_if_no_events_were_admitted(self):
        with self.open() as first, self.open() as second:
            first.claim_observation()
            self.assertEqual(first.status()["events"], {})
            with self.assertRaisesRegex(ValueError, "unused empty outbox"):
                second.claim_observation()
        with self.open() as restarted:
            with self.assertRaisesRegex(ValueError, "unused empty outbox"):
                restarted.claim_observation()


if __name__ == "__main__":
    unittest.main()
