"""Exercise Codex's tool approval path on macOS. The Responses peer is a fixed
loopback script, not a model. No account, provider key, persistent grant or live turn."""
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import threading
import uuid
from http.server import BaseHTTPRequestHandler, HTTPServer

from observer import CASES, NODES, ROOT, SERVER, TOOL, digest
from trial import project_event, verify_receipts


def scripted_peer():
    class Peer(BaseHTTPRequestHandler):
        def log_message(self, *_):
            pass

        def do_POST(self):
            seq = self.server.requests
            self.server.requests += 1
            if self.path != "/v1/responses" or seq > len(CASES):
                self.send_error(400)
                return
            self.rfile.read(int(self.headers["Content-Length"]))  # never retain a prompt
            if seq < len(CASES):
                item = {"type": "function_call", "namespace": "mcp__" + SERVER,
                        "name": TOOL, "call_id": f"fixture-{seq}", "arguments": json.dumps({"sample": CASES[seq]})}
            else:
                item = {"type": "message", "role": "assistant", "id": "fixture-end",
                        "content": [{"type": "output_text", "text": "DONE"}]}
            resp = {"id": f"resp-{seq}", "status": "completed", "output": []}
            events = [{"type": "response.created", "response": {"id": resp["id"]}},
                      {"type": "response.output_item.done", "output_index": 0, "item": item},
                      {"type": "response.completed", "response": resp}]
            data = "".join(f"event: {e['type']}\ndata: {json.dumps(e)}\n\n" for e in events).encode()
            self.send_response(200)
            self.send_header("Content-Type", "text/event-stream")
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)

    server = HTTPServer(("127.0.0.1", 0), Peer)
    server.requests = 0
    return server


def check(case, approved_tool):
    with tempfile.TemporaryDirectory(prefix="w1-approval-") as tmp, scripted_peer() as peer:
        home = Path(tmp)
        profile, workspace = home / "profile", home / "empty"
        profile.mkdir(mode=0o700)
        workspace.mkdir()
        pins, journal = home / "pins.json", home / "boundary.jsonl"
        pins.write_text(json.dumps({node: digest(node) for node in NODES}))
        launch = str(uuid.uuid4())
        observer_args = ["-I", "-B", str(ROOT / "observer.py"), str(journal), str(pins), launch]
        config = f"""model_provider="offline"
model="gpt-6.2-sol"
web_search="disabled"
[analytics]
enabled=false
[feedback]
enabled=false
[model_providers.offline]
name="scripted loopback fixture"
base_url="http://127.0.0.1:{peer.server_port}/v1"
wire_api="responses"
requires_openai_auth=false
request_max_retries=0
stream_max_retries=0
[mcp_servers.{SERVER}]
command={json.dumps(sys.executable)}
args={json.dumps(observer_args)}
enabled_tools=[{json.dumps(TOOL)}]
required=true
"""
        if approved_tool:
            config += f'[mcp_servers.{SERVER}.tools.{approved_tool}]\napproval_mode="approve"\n'
        (profile / "config.toml").write_text(config)
        # Enforce no IP connections outside the single loopback peer, also for
        # children. Codex retains its own read-only workspace sandbox.
        policy = (f'(version 1)(allow default)(deny network-outbound (remote ip "*:*"))'
                  f'(allow network-outbound (remote tcp "localhost:{peer.server_port}"))')
        cmd = ["/usr/bin/sandbox-exec", "-p", policy, "codex", "-a", "never", "exec",
               "--ephemeral", "--trust", "--ignore-rules", "--skip-git-repo-check",
               "--sandbox", "read-only", "--json"]
        for feature in ("shell_tool", "plugins", "hooks", "apps", "multi_agent", "memories", "in_app_browser"):
            cmd += ["--disable", feature]
        cmd.append("Process the two fixed synthetic fixture requests.")
        env = {"PATH": os.environ["PATH"], "HOME": tmp, "CODEX_HOME": str(profile), "LANG": "en_US.UTF-8"}
        thread = threading.Thread(target=peer.serve_forever, daemon=True)
        thread.start()
        try:
            proc = subprocess.run(cmd, cwd=workspace, env=env, text=True, capture_output=True, timeout=45)
        finally:
            peer.shutdown()
            thread.join()
        if proc.returncode or peer.requests != 3:
            raise RuntimeError(f"{case}: CLI {proc.returncode}, loopback requests {peer.requests}; "
                               "approval comparison incomplete")
        events, reasons = [], []
        for line in proc.stdout.splitlines():
            native = json.loads(line)
            projected = project_event(native)
            if projected:
                events.append(projected)
                if projected["event"] == "item.completed":
                    error = json.dumps(native["item"].get("error") or {}).lower()
                    reasons.append("approval-required-with-never" if
                                   "requires approval, but approval policy is never" in error else None)
        ends = [e for e in events if e["event"] == "item.completed"]
        if [e["sample"] for e in ends] != list(CASES):
            raise ValueError(f"{case}: missing or unexpected tool calls")
        if approved_tool == TOOL:
            verify_receipts(events, journal, launch)
            rows = [json.loads(line) for line in journal.read_text().splitlines()]
            if any(reasons):
                raise ValueError("Unexpected denial in the authorized control")
        else:
            rows = []
            if (journal.exists() or reasons != ["approval-required-with-never"] * len(CASES)
                    or not all(e.get("toolStatus") == "failed" and e.get("toolError") for e in ends)):
                raise ValueError(f"{case}: expected approval denial with no boundary journal; observed {reasons}")
        return {"case": case, "approvalPolicy": "never", "onlyApprovedTool": approved_tool,
                "scriptedResponses": peer.requests, "completed": ends,
                "denialReasons": reasons, "boundary": rows}


if __name__ == "__main__":
    output = Path(sys.argv[1])
    if output.exists():
        raise SystemExit("Use a fresh evidence path")
    results = [check(label, tool) for label, tool in [
        ("baseline", None), ("unrelated-tool", "unused_fixture"), ("exact-tool", TOOL)]]
    with output.open("x") as stream:
        json.dump({"kind": "offline-scripted-responses", "codex": subprocess.check_output(
            ["codex", "--version"], text=True).strip(), "results": results}, stream, indent=2)
        stream.write("\n")
