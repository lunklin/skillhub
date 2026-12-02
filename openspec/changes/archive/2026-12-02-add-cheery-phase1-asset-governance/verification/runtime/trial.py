"""One real Codex subscription trial. Retain only allowlisted machine evidence."""
import argparse
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import uuid

from observer import CASES, NODES, ROOT, SERVER, TOOL, binding, digest, workflow_revision


def project_event(event):
    item = event.get("item", {})
    if item.get("type") != "mcp_tool_call" or item.get("tool") != TOOL or item.get("server") != SERVER:
        return None
    args = item.get("arguments", {})
    if isinstance(args, str):
        args = json.loads(args)
    if args.get("sample") not in CASES:
        return None
    row = {"event": event["type"], "item": item["id"], "tool": TOOL, "sample": args["sample"], "server": SERVER}
    if item.get("status") in ("in_progress", "completed", "failed", "declined"):
        row["toolStatus"] = item["status"]
    if item.get("error") or (item.get("result") or {}).get("isError"):
        row["toolError"] = True
    for part in (item.get("result") or {}).get("content", []):
        if part.get("type") == "text":
            try:
                result = json.loads(part["text"])
                expected = binding(result["binding"]["trial"])
                if result["binding"] != expected or result["classification"] not in ("succeeded", "failed"):
                    continue
                row["correlation"] = str(uuid.UUID(result["correlation"]))
                row["binding"] = expected
                row["classification"] = result["classification"]
            except (ValueError, TypeError, KeyError):
                continue
    return row


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("output", type=Path, help="fresh private folder, outside the agent workspace")
    parser.add_argument("--subscription-trial", action="store_true", required=True)
    args = parser.parse_args()
    out = args.output.resolve()
    out.mkdir(mode=0o700, parents=False, exist_ok=False)
    manifest = out / "pins.json"
    context = binding(str(uuid.uuid4()))
    (out / "launch.json").write_text(json.dumps(context, indent=2) + "\n")
    manifest.write_text(json.dumps({n: digest(n) for n in NODES}, indent=2) + "\n")
    codex = shutil.which("codex")
    auth = Path(os.environ.get("CODEX_HOME", Path.home() / ".codex")) / "auth.json"
    with tempfile.TemporaryDirectory(prefix="w1-synthetic-") as temp:
        home = Path(temp)
        workspace = home / "empty-workspace"
        workspace.mkdir()
        # Use the same layout as the verified no-inference app-server fixture.
        # Only this fixed MCP process has a boundary-writing interface. The runtime
        # has no shell tool; no tool exposes an event publisher or a journal path.
        journal = home / "boundary.jsonl"
        local_manifest = home / "pins.json"
        shutil.copyfile(manifest, local_manifest)
        profile = home / ".codex"
        profile.mkdir(mode=0o700)
        (profile / "auth.json").symlink_to(auth.resolve(strict=True))
        env = {"HOME": str(home), "CODEX_HOME": str(profile), "PATH": os.environ["PATH"],
               "LANG": "en_US.UTF-8", "OPENAI_API_KEY": "", "CODEX_API_KEY": ""}
        status = subprocess.run([codex, "login", "status"], env=env, capture_output=True, text=True)
        if status.returncode or "ChatGPT" not in status.stdout + status.stderr:
            raise RuntimeError("ChatGPT subscription login required")
        # The temporary CODEX_HOME has no user config. --trust records only here.
        cmd = [codex, "-a", "never", "exec", "--ignore-rules",
               "--skip-git-repo-check", "--trust", "--ephemeral", "--sandbox", "read-only", "--json",
               "-m", "gpt-6.2-sol", "-c", 'forced_login_method="chatgpt"', "-c", 'model_provider="openai"',
               "-c", 'model_reasoning_effort="low"', "-c", 'web_search="disabled"']
        for feature in ("shell_tool", "plugins", "hooks", "apps", "multi_agent", "memories", "in_app_browser"):
            cmd.extend(["--disable", feature])
        for key, value in {"command": sys.executable, "args": ["-I", "-B", str(ROOT / "observer.py"),
                str(journal), str(local_manifest), context["trial"]], "required": True,
                "enabled_tools": [TOOL]}.items():
            cmd.extend(["-c", f"mcp_servers.w1fixture.{key}={json.dumps(value)}"])
        cmd.append("Use only the w1fixture run_pinned_sample tool. Call it once with sample-ok, "
                   "then once with sample-invalid. The second is a deliberately invalid synthetic sample. "
                   "Do not retry. Do not use other tools. After both results reply DONE.")
        # Full provider JSONL (including assistant text) never goes to disk.
        run = subprocess.run(cmd, cwd=workspace, env=env, capture_output=True, text=True, timeout=150)
        events = []
        types = set()
        for line in run.stdout.splitlines():
            event = json.loads(line)
            types.add((event.get("type", ""), event.get("item", {}).get("type", "")))
            row = project_event(event)
            if row:
                events.append(row)
        (out / "codex-events.jsonl").write_text("".join(json.dumps(r) + "\n" for r in events))
        summary = {"agent": subprocess.check_output([codex, "--version"], text=True).strip(),
                   "modelRequested": "gpt-6.2-sol", "exitCode": run.returncode,
                   "eventTypes": sorted(types), "callItems": len(events)}
        (out / "agent.json").write_text(json.dumps(summary, indent=2) + "\n")
        if journal.exists():
            shutil.copyfile(journal, out / "boundary.jsonl")
        print(json.dumps(summary))
        if run.returncode:
            raise RuntimeError("Runtime exited unsuccessfully")
        verify_receipts(events, journal, context["trial"])


def verify_receipts(events, journal, expected_trial):
    if not journal.exists():
        raise RuntimeError("No boundary journal; tool requests alone are not execution")
    rows = [json.loads(line) for line in journal.read_text().splitlines()]
    context = binding(expected_trial)
    if len(events) != 4 or len({e["item"] for e in events}) != 2:
        raise ValueError("Expected exactly two distinct tool items")
    if len(rows) != 12 or len({r["id"] for r in rows}) != 12 or len({r["run"] for r in rows}) != 6:
        raise ValueError("Expected two observed workflows of three nodes with start/end")
    if any(r.get("binding") != context or r.get("version") != "1.0.0" for r in rows):
        raise ValueError("Unexpected source, principal, launch or version")
    pins = {node: digest(node) for node in NODES}
    revisions = {**pins, "workflow": workflow_revision(pins)}
    for case, terminal in zip(CASES, ("succeeded", "failed")):
        calls = [e for e in events if e.get("sample") == case]
        if ([e["event"] for e in calls] != ["item.started", "item.completed"]
                or any(e.get("server") != SERVER or e.get("tool") != TOOL for e in calls)
                or calls[0]["item"] != calls[1]["item"] or calls[1].get("toolError")
                or calls[1].get("toolStatus") != "completed" or calls[1].get("binding") != context
                or calls[1].get("classification") != terminal):
            raise ValueError("Incomplete or failed call")
        steps = [r for r in rows if r["case"] == case]
        if [(r["asset"], r["state"]) for r in steps] != [
                ("workflow", "started"), ("entry", "started"), ("classifier", "started"),
                ("classifier", terminal), ("entry", terminal), ("workflow", terminal)]:
            raise ValueError("Unexpected node sequence")
        ids = [r["run"] for r in steps]
        if (len(set(ids)) != 3 or ids != ids[::-1] or ids[0] != calls[1].get("correlation")
                or [r["parent"] for r in steps] != [None, ids[0], ids[1], ids[1], ids[0], None]):
            raise ValueError("Missing correlation or incorrect parent")
        for r in steps:
            if r["revision"] != revisions[r["asset"]]:
                raise ValueError("Wrong fixed revision")


if __name__ == "__main__":
    main()
