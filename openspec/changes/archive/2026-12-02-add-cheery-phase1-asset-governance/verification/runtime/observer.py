"""W1 fixture only. One stdio MCP tool; no arbitrary paths, commands or event writes."""
import datetime
import hashlib
import json
import os
from pathlib import Path
import subprocess
import sys
import uuid

ROOT = Path(__file__).resolve().parent
NODES = ("entry", "classifier")
CASES = ("sample-ok", "sample-invalid")
TOOL = "run_pinned_sample"
SERVER = "w1fixture"
SOURCE = "synthetic-controlled-runner"
PRINCIPAL = "service:synthetic-controlled-runner"


def binding(trial):
    # Server-owned fixture identity. The only model-facing input is the sample enum.
    return {"trial": str(uuid.UUID(trial)), "source": SOURCE, "principal": PRINCIPAL, "server": SERVER}


def workflow_revision(pins):
    spec = {"nodes": pins, "runner": hashlib.sha256(Path(__file__).read_bytes()).hexdigest()}
    return hashlib.sha256(json.dumps(spec, sort_keys=True).encode()).hexdigest()


def digest(node):
    # Bind both the actual executable and the SKILL descriptor, by filename.
    data = {name: hashlib.sha256((ROOT / node / name).read_bytes()).hexdigest()
            for name in ("SKILL.md", "step.py")}
    return hashlib.sha256(json.dumps(data, sort_keys=True).encode()).hexdigest()


def record(journal, run, parent, node, revision, state, case, boundary, context):
    row = {"id": str(uuid.uuid4()), "at": datetime.datetime.now(datetime.timezone.utc).isoformat(),
           "run": run, "parent": parent, "asset": node, "revision": revision,
           "version": "1.0.0", "state": state, "case": case, "boundary": boundary, "binding": context}
    with journal.open("a", encoding="utf-8") as stream:
        stream.write(json.dumps(row, sort_keys=True) + "\n")
        stream.flush()
        os.fsync(stream.fileno())


def invoke(case, journal, pins, context):
    if case not in CASES or any(digest(node) != pins[node] for node in NODES):
        raise ValueError("unrecognized sample or revision")
    workflow, entry, child = (str(uuid.uuid4()) for _ in range(3))
    wrev = workflow_revision(pins)

    def observed(run, parent, node, state, boundary):
        record(journal, run, parent, node, wrev if node == "workflow" else pins[node],
               state, case, boundary, context)

    def step(node):
        return subprocess.run([sys.executable, "-I", "-B", str(ROOT / node / "step.py"), case],
                              cwd=ROOT / node, env={}, capture_output=True, timeout=5, check=False)

    observed(workflow, None, "workflow", "started", "fixture-runner")
    observed(entry, workflow, "entry", "started", "fixture-runner")
    selected = step("entry")
    success = selected.returncode == 0 and selected.stdout.strip() == b"invoke-classifier"
    if success:
        observed(child, entry, "classifier", "started", "subprocess")
        result = step("classifier")
        success = result.returncode == 0 and result.stdout.strip() == b"synthetic-document"
        observed(child, entry, "classifier", "succeeded" if success else "failed", "subprocess")
    terminal = "succeeded" if success else "failed"
    observed(entry, workflow, "entry", terminal, "fixture-runner")
    observed(workflow, None, "workflow", terminal, "fixture-runner")
    return {"correlation": workflow, "classification": terminal, "binding": context}


def serve(journal, manifest, trial):
    pins = json.loads(manifest.read_text())
    context = binding(trial)
    for line in sys.stdin:
        request = json.loads(line)
        if "id" not in request:
            continue
        method = request.get("method")
        params = request.get("params", {})
        reply = {"jsonrpc": "2.0", "id": request["id"]}
        if method == "initialize":
            reply["result"] = {"protocolVersion": params["protocolVersion"],
                               "capabilities": {"tools": {}},
                               "serverInfo": {"name": "w1-synthetic", "version": "1.0.0"}}
        elif method == "tools/list":
            reply["result"] = {"tools": [{"name": TOOL, "description": "Execute one pinned synthetic sample.",
                "inputSchema": {"type": "object", "properties": {"sample": {"enum": list(CASES), "type": "string"}},
                                "required": ["sample"], "additionalProperties": False}}]}
        elif method == "tools/call" and params.get("name") == TOOL:
            try:
                args = params["arguments"]
                if set(args) != {"sample"}:
                    raise ValueError("unexpected arguments")
                result = invoke(args["sample"], journal, pins, context)
                reply["result"] = {"content": [{"type": "text", "text": json.dumps(result)}]}
            except (KeyError, ValueError, subprocess.SubprocessError):
                reply["result"] = {"isError": True, "content": [{"type": "text", "text": "fixture rejected"}]}
        elif method in ("ping", "resources/list", "resources/templates/list"):
            reply["result"] = {"resources/list": {"resources": []},
                               "resources/templates/list": {"resourceTemplates": []}}.get(method, {})
        else:
            reply["error"] = {"code": -32601, "message": "method not supported"}
        print(json.dumps(reply), flush=True)


if __name__ == "__main__":
    serve(Path(sys.argv[1]), Path(sys.argv[2]), sys.argv[3])
