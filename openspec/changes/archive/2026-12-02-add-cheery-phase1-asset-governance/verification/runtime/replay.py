"""No model invocation. Replay the recorded *requests* via a real, uncredentialed
Codex app-server thread. The resulting boundary evidence is from replay only."""
import json
import os
from pathlib import Path
import queue
import shutil
import subprocess
import sys
import tempfile
import threading
import uuid

from observer import CASES, NODES, ROOT, SERVER, TOOL, binding, digest
from trial import verify_receipts


def main(request_file, out):
    out.mkdir(mode=0o700, exist_ok=False)
    rows = [json.loads(l) for l in request_file.read_text().splitlines()]
    starts = [r for r in rows if r["event"] == "item.started" and r["tool"] == TOOL]
    if [r["sample"] for r in starts] != list(CASES):
        raise ValueError("Expected the two allowlisted requests from the isolated trial")
    context = binding(str(uuid.uuid4()))
    (out / "launch.json").write_text(json.dumps(context, indent=2) + "\n")
    with tempfile.TemporaryDirectory(prefix="w1-replay-") as temp:
        home = Path(temp)
        workspace = home / "empty"
        profile = home / "profile"
        workspace.mkdir()
        profile.mkdir()
        manifest, boundary = home / "pins.json", home / "boundary.jsonl"
        manifest.write_text(json.dumps({n: digest(n) for n in NODES}, indent=2) + "\n")
        (profile / "config.toml").write_text(
            f'[projects.{json.dumps(str(workspace.resolve()))}]\ntrust_level="trusted"\n'
            f'[mcp_servers.w1fixture]\ncommand={json.dumps(sys.executable)}\n'
            f'args={json.dumps(["-I", "-B", str(ROOT / "observer.py"), str(boundary), str(manifest), context["trial"]])}\n'
            'required=true\n')
        env = {"HOME": temp, "CODEX_HOME": str(profile), "PATH": os.environ["PATH"],
               "OPENAI_API_KEY": "", "CODEX_API_KEY": ""}
        proc = subprocess.Popen(["codex", "app-server", "--stdio"], cwd=workspace, env=env,
                                stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL,
                                text=True)
        incoming = queue.Queue()
        def receive():
            for line in proc.stdout:
                incoming.put(json.loads(line))
        threading.Thread(target=receive, daemon=True).start()
        def call(i, method, params):
            proc.stdin.write(json.dumps({"method": method, "params": params, "id": i}) + "\n")
            proc.stdin.flush()
            while True:
                reply = incoming.get(timeout=20)
                if reply.get("id") == i:
                    if "error" in reply:
                        raise RuntimeError(method + " unavailable")
                    return reply["result"]
        try:
            call(1, "initialize", {"clientInfo": {"name": "w1_replay", "version": "1"},
                                   "capabilities": {"experimentalApi": True}})
            proc.stdin.write('{"method":"initialized"}\n')
            proc.stdin.flush()
            thread = call(2, "thread/start", {"cwd": str(workspace.resolve()), "ephemeral": True,
                          "approvalPolicy": "never", "sandbox": "read-only"})["thread"]["id"]
            verified = []
            for i, req in enumerate(starts, start=3):
                result = call(i, "mcpServer/tool/call", {"threadId": thread, "server": SERVER,
                              "tool": TOOL, "arguments": {"sample": req["sample"]}})
                body = json.loads(result["content"][0]["text"])
                if result.get("isError"):
                    raise RuntimeError("Fixture rejected")
                # These are harness receipts, not a reconstruction of live Codex output.
                replay_start = {**req, "server": SERVER}
                verified.extend([replay_start, {**replay_start, "event": "item.completed", "toolStatus": "completed",
                                                 "binding": body["binding"], "classification": body["classification"],
                                                 "correlation": body["correlation"]}])
            verify_receipts(verified, boundary, context["trial"])
            shutil.copyfile(manifest, out / "pins.json")
            shutil.copyfile(boundary, out / "boundary.jsonl")
            (out / "replay-receipts.jsonl").write_text("".join(json.dumps(x) + "\n" for x in verified))
        finally:
            proc.terminate()
            proc.wait(timeout=5)


if __name__ == "__main__":
    main(Path(sys.argv[1]), Path(sys.argv[2]))
