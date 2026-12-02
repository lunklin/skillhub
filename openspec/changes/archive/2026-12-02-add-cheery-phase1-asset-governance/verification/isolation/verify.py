"""W1-C: disposable local Docker projects only; never target an existing stack."""
import argparse
import datetime
import hashlib
import http.client
import json
import os
from pathlib import Path
import secrets
import subprocess
import tempfile
import uuid

BASE = "2f908c6657b7b0d5de0ab44028ebe3e80184c341"


def cmd(args, stdin=None, check=True):
    return subprocess.run(args, input=stdin, capture_output=True, timeout=120, check=check)


def text(args):
    return cmd(args).stdout.decode().strip()


def check_preview(port, expected):
    with_http = http.client.HTTPConnection("127.0.0.1", port, timeout=4)
    try:
        with_http.request("GET", "/")
        res = with_http.getresponse()
        assert res.status == 200 and res.read().decode().strip() == expected
    finally:
        with_http.close()


def main():
    if not __debug__:
        raise RuntimeError("Assertions must be enabled")
    args = argparse.ArgumentParser()
    args.add_argument("--isolated-trial", action="store_true", required=True)
    args.add_argument("record", type=Path)
    out = args.parse_args().record.resolve()
    if out.exists():
        raise SystemExit("Use a new evidence path")
    if os.environ.get("DOCKER_HOST"):
        raise SystemExit("Explicit Docker host is not allowed")
    context = text(["docker", "context", "show"])
    endpoint = text(["docker", "context", "inspect", context, "--format", "{{.Endpoints.docker.Host}}"])
    if not endpoint.startswith("unix://"):
        raise SystemExit("Local Docker context required")
    docker = ["docker", "--context", context]
    before = set(text(docker + ["ps", "-q", "--no-trunc"]).split())
    def image(tag):
        return text(docker + ["image", "inspect", tag, "--format", "{{.Id}}"])

    pg, nginx = image("postgres:16-alpine"), image("nginx:1.29-alpine")
    evidence = {"baseline": BASE, "imageIds": [pg, nginx], "checks": []}
    def log(name, **facts):
        evidence["checks"].append({"check": name, **facts})

    token = uuid.uuid4().hex[:12]
    trees, stacks = [], []
    with tempfile.TemporaryDirectory(prefix="w1-sandbox-") as temp:
        try:
            for slot in ("a", "b"):
                project = f"w1test{token}{slot}"
                for kind, flag in (("container", "-aq"), ("network", "-q"), ("volume", "-q")):
                    if text(docker + [kind, "ls", flag, "--filter", "label=com.docker.compose.project=" + project]):
                        raise RuntimeError("Unexpected existing project")
                work = Path(temp) / slot
                cmd(["git", "worktree", "add", "--quiet", "--detach", str(work), BASE])
                trees.append(work)
                assert text(["git", "-C", str(work), "rev-parse", "HEAD"]) == BASE
                folder = work / ".trellis/tasks/w1-ephemeral"
                folder.mkdir(parents=True, mode=0o700)
                index = folder / "index.html"
                index.write_text("synthetic-slot-" + slot)
                empty = folder / "empty.env"
                empty.touch(mode=0o600)
                spec = {"services": {
                    "db": {"image": pg, "environment": {"POSTGRES_PASSWORD": secrets.token_hex(24)},
                           "volumes": ["data:/var/lib/postgresql/data"],
                           "healthcheck": {"test": ["CMD", "pg_isready", "-U", "postgres"],
                                           "interval": "1s", "timeout": "2s", "retries": 35}},
                    "preview": {"image": nginx, "networks": ["front"],
                                "ports": [{"target": 80, "published": "0", "host_ip": "127.0.0.1"}],
                                "volumes": [f"{index}:/usr/share/nginx/html/index.html:ro"]}},
                    "volumes": {"data": {}}, "networks": {"default": {"internal": True},
                    "front": {"driver_opts": {"com.docker.network.bridge.enable_ip_masquerade": "false"}}}}
                cfg = folder / "compose.json"
                cfg.touch(mode=0o600)
                cfg.write_text(json.dumps(spec))
                cli = docker + ["compose", "-p", project, "--project-directory", str(folder),
                                "--env-file", str(empty), "-f", str(cfg)]
                stacks.append((project, cli))
                effective = json.loads(text(cli + ["config", "--format", "json"]))
                assert effective["networks"]["default"]["internal"] and "ports" not in effective["services"]["db"]
                assert effective["volumes"]["data"]["name"] == project + "_data"
                cmd(cli + ["up", "--no-build", "--pull", "never", "-d", "--wait", "--wait-timeout", "65"])
                dbid = text(cli + ["ps", "-q", "db"])
                mounts = json.loads(text(docker + ["inspect", "--format", "{{json .Mounts}}", dbid]))
                data = next(m for m in mounts if m["Destination"] == "/var/lib/postgresql/data")
                assert data["Type"] == "volume" and data["Name"] == project + "_data"
                log("independent-checkout-and-project", slot=slot, revision=BASE,
                    project=project, databaseVolume=data["Name"], isolatedNetwork=True)

            def sql(cli, query):
                return cmd(cli + ["exec", "-T", "db", "psql", "-XqAt", "-U", "postgres", "-v",
                                  "ON_ERROR_STOP=1"], query.encode()).stdout.decode().strip()

            ports = []
            for slot, (_, cli) in zip(("a", "b"), stacks):
                sql(cli, f"CREATE TABLE w1_marker(v text); INSERT INTO w1_marker VALUES ('{slot}');")
                assert sql(cli, "SELECT v FROM w1_marker;") == slot
                addr = text(cli + ["port", "preview", "80"])
                host, port = addr.rsplit(":", 1)
                assert host == "127.0.0.1" and int(port) > 0, "preview has no loopback port"
                ports.append(int(port))
                check_preview(ports[-1], "synthetic-slot-" + slot)
                log("marker-and-loopback-preview", slot=slot, marker=sql(cli, "SELECT v FROM w1_marker;"),
                    postgresVersion=sql(cli, "SHOW server_version_num;"), assignedLoopbackPort=ports[-1], http=200)
            assert len(set(ports)) == 2
            for src, dst in ((0, 1), (1, 0)):
                dbid = text(stacks[dst][1] + ["ps", "-q", "db"])
                ip = text(docker + ["inspect", "--format",
                          "{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}", dbid])
                rc = cmd(stacks[src][1] + ["exec", "-T", "db", "pg_isready", "-t", "2", "-h", ip],
                         check=False).returncode
                assert rc == 2, "foreign DB should not answer"
                log("cross-project-db-unreachable", direction="ab" if src == 0 else "ba", pgIsReady=rc)
            a, b = (v[1] for v in stacks)
            dump = cmd(a + ["exec", "-T", "db", "pg_dump", "-Fc", "-U", "postgres",
                             "-t", "w1_marker", "postgres"]).stdout
            sql(a, "UPDATE w1_marker SET v='changed';")
            assert sql(a, "SELECT v FROM w1_marker;") == "changed"
            cmd(a + ["exec", "-T", "db", "pg_restore", "--exit-on-error", "--clean",
                     "--if-exists", "-U", "postgres", "-d", "postgres"], dump)
            assert sql(a, "SELECT v FROM w1_marker;") == "a"
            log("snapshot-and-restore", restored="a", backupSHA256=hashlib.sha256(dump).hexdigest())
            cmd(a + ["down", "--volumes"])
            assert sql(b, "SELECT v FROM w1_marker;") == "b"
            check_preview(ports[1], "synthetic-slot-b")
            log("independent-teardown", survivingMarker="b", survivingPreview=200, distinctPorts=True)
        finally:
            for project, cli in reversed(stacks):
                cmd(cli + ["down", "--volumes"])
                for resource, flag in (("container", "-aq"), ("network", "-q"), ("volume", "-q")):
                    left = text(docker + [resource, "ls", flag, "--filter", "label=com.docker.compose.project=" + project])
                    assert not left, f"leftover test {resource}"
            for work in reversed(trees):
                # Only this fresh temporary checkout, and only our own ignored files.
                assert not text(["git", "-C", str(work), "status", "--porcelain"])
                cmd(["git", "worktree", "remove", str(work)])
            after = set(text(docker + ["ps", "-q", "--no-trunc"]).split())
            log("cleanup", testResourcesRemaining=0, existingRunningContainersRetained=before <= after)
            evidence["timestamp"] = datetime.datetime.now(datetime.timezone.utc).isoformat()
            out.write_text(json.dumps(evidence, indent=2) + "\n")
            assert before <= after, "pre-existing container stopped during test"


if __name__ == "__main__":
    main()
