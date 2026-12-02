"""Observe and submit the two authorized synthetic cases through SkillHub v1."""

import argparse
from datetime import datetime
from hashlib import sha256
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import uuid

from outbox import Outbox, TlsSender, pilot_origin, private_file, validate


sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "runtime"))
from observer import CASES, NODES, ROOT, SERVER, TOOL, binding, digest, workflow_revision
from trial import project_event, verify_receipts


def native_fingerprint(node):
    listing = "".join(f"{name}:{sha256((ROOT / node / name).read_bytes()).hexdigest()}\n"
                      for name in ("SKILL.md", "step.py"))
    return "sha256:" + sha256(listing.encode()).hexdigest()


def output(path, value):
    with path.open("x", encoding="utf-8") as stream:
        json.dump(value, stream, indent=2)
        stream.write("\n")


def approved_pins(fixture):
    pins = {node: fixture["refs"][node] for node in (*NODES, "workflow")}
    for node, ref in pins.items():
        fixed = ref["versionRef"]
        asset_type = "workflow" if node == "workflow" else "skill"
        if ref["resolvedVersion"] != "1.0.0" or fixed["assetRef"]["assetType"] != asset_type:
            raise ValueError("expected the approved fixed synthetic asset version")
        if node in NODES and ref.get("packageFingerprint") != native_fingerprint(node):
            raise ValueError("local mounted files differ from the exact catalog package")
        validate({"eventId": str(uuid.uuid4()), "runId": str(uuid.uuid4()), "sequence": 1,
                  "eventType": "started", "occurredAt": "2000-01-01T00:00:00Z", **wire_base(fixture, ref)},
                 fixture["namespace"], fixture["registryId"])
    return pins


def wire_base(fixture, ref):
    return {"schemaVersion": 1, "adapterVersion": "t05-pilot-1", "namespace": fixture["namespace"],
            "versionRef": ref["versionRef"], "resolvedVersion": ref["resolvedVersion"], "evidence": "runtime_observed",
            **({"packageFingerprint": ref["packageFingerprint"]} if "packageFingerprint" in ref else {})}


def collect(rows, fixture, pins):
    roots = {row["case"]: row["run"] for row in rows if row["asset"] == "workflow" and row["state"] == "started"}
    starts = {}
    for row in rows:
        run_id = row["run"]
        observed = datetime.fromisoformat(row["at"])
        began = row["state"] == "started"
        if began:
            starts[run_id] = observed
        elif observed < starts[run_id]:
            raise ValueError("runtime terminal precedes its start")
        ancestry = {"rootRunId": roots[row["case"]], "parentRunId": row["parent"]} if row["parent"] else {}
        yield {**wire_base(fixture, pins[row["asset"]]), **ancestry, "eventId": row["id"], "runId": run_id,
               "sequence": 1 if began else 2, "eventType": row["state"], "occurredAt": row["at"]}


def observe(fixture, outbox, evidence_dir):
    pins = approved_pins(fixture)
    evidence_dir.mkdir(mode=0o700, exist_ok=False)
    codex = shutil.which("codex")
    if codex is None:
        raise RuntimeError("Codex CLI is required")
    source_auth = Path(os.environ.get("CODEX_HOME", Path.home() / ".codex")) / "auth.json"
    trial = str(uuid.uuid4())
    revisions = {node: digest(node) for node in NODES}
    output(evidence_dir / "pins.json", {"trial": trial, "revisions": {**revisions, "workflow": workflow_revision(revisions)},
                                       "versions": pins, "sourceId": fixture["sourceId"]})
    with tempfile.TemporaryDirectory(prefix="t05-synthetic-runtime-") as temp:
        home = Path(temp)
        workspace, profile = home / "empty", home / ".codex"
        workspace.mkdir(mode=0o700)
        profile.mkdir(mode=0o700)
        shutil.copyfile(source_auth.resolve(strict=True), profile / "auth.json")
        (profile / "auth.json").chmod(0o600)
        manifest, journal = home / "pins.json", home / "boundary.jsonl"
        output(manifest, revisions)
        env = {"HOME": str(home), "CODEX_HOME": str(profile), "PATH": os.environ["PATH"],
               "LANG": "en_US.UTF-8", "OPENAI_API_KEY": "", "CODEX_API_KEY": ""}
        status = subprocess.run([codex, "login", "status"], env=env, capture_output=True, text=True, timeout=15)
        if status.returncode or "ChatGPT" not in status.stdout + status.stderr:
            raise RuntimeError("active ChatGPT subscription login required; no API credential fallback")
        cmd = [codex, "-a", "never", "exec", "--ignore-rules", "--skip-git-repo-check", "--trust", "--ephemeral",
               "--sandbox", "read-only", "--json", "-m", "gpt-6.2-sol", "-c", 'forced_login_method="chatgpt"',
               "-c", 'model_provider="openai"', "-c", 'model_reasoning_effort="low"', "-c", 'web_search="disabled"']
        for feature in ("shell_tool", "plugins", "hooks", "apps", "multi_agent", "memories", "in_app_browser"):
            cmd.extend(["--disable", feature])
        settings = {"command": sys.executable, "args": ["-I", "-B", str(ROOT / "observer.py"),
                    str(journal), str(manifest), trial], "required": True, "enabled_tools": [TOOL]}
        for key, value in settings.items():
            cmd.extend(["-c", f"mcp_servers.{SERVER}.{key}={json.dumps(value)}"])
        cmd.extend(["-c", f'mcp_servers.{SERVER}.tools.{TOOL}.approval_mode="approve"'])
        cmd.append(f"Use only {SERVER} {TOOL}. Call it once with {CASES[0]}, then once with {CASES[1]}. "
                   "The second is a deliberately invalid synthetic sample. Do not retry or use other tools. Reply DONE.")
        outbox.claim_observation()
        run = subprocess.run(cmd, cwd=workspace, env=env, capture_output=True, text=True, timeout=150)
        raw_events = [json.loads(line) for line in run.stdout.splitlines()]
        events = [row for event in raw_events if (row := project_event(event)) is not None]
        output(evidence_dir / "agent.json", {
            "runtime": subprocess.check_output([codex, "--version"], text=True).strip(),
            "modelRequested": "gpt-6.2-sol", "exitCode": run.returncode,
            "completedTurns": sum(event.get("type") == "turn.completed" for event in raw_events),
            "toolEvents": events, "binding": binding(trial),
        })
        if run.returncode or sum(event.get("type") == "turn.completed" for event in raw_events) != 1:
            raise RuntimeError("the isolated synthetic Agent turn did not complete")
        verify_receipts(events, journal, trial)
        rows = [json.loads(line) for line in journal.read_text().splitlines()]
        payloads = list(collect(rows, fixture, pins))
        output(evidence_dir / "observed.json", rows)
        output(evidence_dir / "events.json", payloads)
        outbox.enqueue(payloads)
        return {"queued": len(payloads), "observedRuns": len({row["run"] for row in rows})}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--origin", required=True)
    parser.add_argument("--fixture", required=True, type=Path)
    parser.add_argument("--outbox", required=True, type=Path)
    commands = parser.add_subparsers(dest="command", required=True)
    live = commands.add_parser("observe")
    live.add_argument("--authorized-synthetic-trial", required=True, action="store_true")
    live.add_argument("--evidence", required=True, type=Path)
    drain = commands.add_parser("drain")
    drain.add_argument("--ca", required=True, type=Path)
    drain.add_argument("--credential-file", required=True, type=Path)
    commands.add_parser("status")
    args = parser.parse_args()
    os.umask(0o077)
    pilot_origin(args.origin)
    fixture = json.loads(private_file(args.fixture).read_text())
    with Outbox(args.outbox, origin=args.origin, registry=fixture["registryId"], namespace=fixture["namespace"],
                source=fixture["sourceId"], credential_fingerprint=fixture["sourceCredentialFingerprint"]) as outbox:
        if args.command == "observe":
            result = observe(fixture, outbox, args.evidence)
        elif args.command == "drain":
            transport = TlsSender(args.origin, args.ca, args.credential_file,
                                  credential_fingerprint=outbox.credential_fingerprint)
            result = outbox.drain(transport)
        else:
            result = outbox.status()
    print(json.dumps(result, sort_keys=True))


if __name__ == "__main__":
    main()
