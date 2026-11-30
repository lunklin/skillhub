"""Regression cases for an independent review: vary one field of a known good replay."""
from copy import deepcopy
import json
from pathlib import Path
import sys
import tempfile

from trial import project_event, verify_receipts


def main(replay):
    launch = json.loads((replay / "launch.json").read_text())["trial"]
    calls = [json.loads(l) for l in (replay / "replay-receipts.jsonl").read_text().splitlines()]
    journal = [json.loads(l) for l in (replay / "boundary.jsonl").read_text().splitlines()]
    verify_receipts(calls, replay / "boundary.jsonl", launch)
    if project_event({"type": "item.completed", "item": {
            "id": "one", "type": "mcp_tool_call", "server": "other", "tool": "run_pinned_sample",
            "arguments": {"sample": "sample-ok"}}}) is not None:
        raise AssertionError("foreign server accepted")
    cases = {
        "absentPrincipal": lambda c, j: j[0]["binding"].pop("principal"),
        "wrongSource": lambda c, j: j[0]["binding"].update(source="other"),
        "wrongPrincipal": lambda c, j: c[1]["binding"].update(principal="service:other"),
        "missingBinding": lambda c, j: c[1].pop("binding"),
        "differentLaunch": lambda c, j: c[1]["binding"].update(trial="not-this-launch"),
        "differentServer": lambda c, j: c[1].update(server="other"),
        "failedToolTransport": lambda c, j: c[1].update(toolStatus="failed"),
        "missingToolStatus": lambda c, j: c[1].pop("toolStatus"),
        "wrongWorkflowRevision": lambda c, j: j[0].update(revision="0" * 64),
        "wrongChildRevision": lambda c, j: j[2].update(revision="0" * 64),
        "wrongClassification": lambda c, j: c[3].update(classification="succeeded"),
        "unpairedReceipt": lambda c, j: c[3].update(correlation=c[1]["correlation"]),
    }
    with tempfile.TemporaryDirectory() as temp:
        path = Path(temp) / "edited.jsonl"
        for name, mutate in cases.items():
            c, j = deepcopy(calls), deepcopy(journal)
            mutate(c, j)
            path.write_text("".join(json.dumps(row) + "\n" for row in j))
            try:
                verify_receipts(c, path, launch)
            except ValueError:
                continue
            raise AssertionError(f"{name}: verifier accepted a mutated receipt")
    print(json.dumps({"validReplay": "pass", "businessFailureWithSuccessfulTransport": "pass",
                      "foreignServerProjection": "rejected", "mutationsRejected": list(cases)}, indent=2))


if __name__ == "__main__":
    main(Path(sys.argv[1]))
