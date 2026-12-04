---
description: "Troubleshoot health checks, API 502s, sessions, configuration, ports, database volumes, and development startup."
---

# Troubleshoot deployment and service failures

This guide is for deployment operators and source developers. Record the instance URL, deployment method, and version first. Run Docker commands from the directory that contains the instance’s `compose.release.yml`. Retain its project name, environment file, and overrides. For Kubernetes, use the instance’s namespace and resource names. [Kustomize operations](./kubernetes.html)

## Check health and the running version {#health-and-version}

From the release Compose directory, check the services and the health endpoint in the running Java container.

```bash
docker compose --env-file .env.release -f compose.release.yml ps
docker compose --env-file .env.release -f compose.release.yml exec -T server \
  wget -qO- http://127.0.0.1:8080/actuator/health
```

The health endpoint should return `"status":"UP"`. If the service fails to start, check the startup error first. After health passes, verify sign-in and a representative operation through the public entry point. The default endpoints are `/actuator/health` and `/actuator/info`. Check the deployment configuration for metrics exposure and Prometheus export. [Observability guide](https://github.com/iflytek/skillhub/blob/main/docs/observability-developer-guide.md)

Read the actual image from the running container. Use the response’s `requestId` to find related logs. Remove credentials and signed URLs before sharing output.

```bash
server_id=$(docker compose --env-file .env.release -f compose.release.yml ps -q server)
docker inspect --format '{{.Config.Image}} {{.Image}}' "$server_id"
skillhub version
```

If `server_id` is empty, locate the correct project and check its containers. Base source customizations on the corresponding version and build files. [Development handbook](https://github.com/iflytek/skillhub/blob/main/docs/dev-workflow.md)

## The page loads but the API returns 502 {#api-502}

1. Check Server with the commands above. The Web container can still serve static files during a Server failure.
2. Read recent Server startup logs in the same runtime directory. On initial failure, check Flyway, database access, Redis, and the required anonymous download cookie signing secret.
3. If Server is healthy, check the Web container’s `SKILLHUB_API_UPSTREAM` and container networking. Release Compose defaults to `http://server:8080`. Retry `/api/v1/auth/methods` through the public URL. A successful response lists the instance’s configured sign-in methods.

```bash
docker compose --env-file .env.release -f compose.release.yml logs --tail=100 server
```

If the signing secret is missing or still a placeholder, set a random value of at least 32 characters in the private instance configuration. Recreate Server. Retain the existing secret on an instance with a stable value.

## Sign-in returns to the sign-in page {#login-session}

1. In the browser’s network panel, check the sign-in response and the next identity request. Record the error if sign-in fails. When sign-in succeeds but the identity request returns 401, check whether the browser stored and sent the session cookie.
2. Check the final URL’s host, scheme, port, and subpath against `SKILLHUB_PUBLIC_BASE_URL`. If the ingress proxy terminates HTTPS, check forwarded headers and `SESSION_COOKIE_SECURE` for that topology. Enable trust for the forwarded scheme only after the proxy replaces client-supplied forwarding headers.
3. If the browser sent the cookie, check Server’s Redis session connection. Keep the original database and storage volumes. After repair, sign in at the public URL and refresh to verify the session.

[Deployment and acceptance](./deployment.html)

## Configuration changes or port conflicts {#config-and-ports}

Check the actual `--env-file` and configuration source. `.env.release.example` is the template for a new instance. For an existing instance, edit the required keys in the original configuration. Compose `restart` keeps the current container environment. Update the affected service with the original project arguments.

```bash
docker compose --env-file .env.release -f compose.release.yml up -d server
```

Identify the existing listener before changing a conflicting port. On macOS or Linux with `lsof` installed, run these read-only checks.

```bash
lsof -nP -iTCP:80 -sTCP:LISTEN
lsof -nP -iTCP:8080 -sTCP:LISTEN
```

The default release Compose host ports are 80 for Web and 8080 for the API. Adjust `WEB_PORT` or `API_PORT` for the conflict. Update the public URL and proxy settings when the public entry point changes. After the update, check the port mapping in `ps` and access the site.

## PostgreSQL cannot write to its volume {#postgres-volume}

When PostgreSQL cannot write `postmaster.pid` or `pg_wal`, inspect the running container’s mount. Release Compose uses the named volume `postgres_data` by default. With a custom bind mount, determine the postgres user and group in the actual image and check the host directory permissions. Check any restrictions from SELinux, AppArmor, or the storage system.

Back up the data and identify the existing data directory and restore location before repairing permissions or switching volumes. On a copy, verify that PostgreSQL can write, Flyway validation passes, and the original data is readable. [Database and storage](./deployment.html#database-and-storage)

## Local development fails to start {#local-development}

Run development checks from the repository root. Use `make dev-logs SERVICE=backend` for the backend log. Use the first reported error to distinguish dependency downloads, JDK versions, and port conflicts. [Development handbook](https://github.com/iflytek/skillhub/blob/main/docs/dev-workflow.md)

### Maven dependency download {#maven-download}

For `Could not transfer artifact`, check the failing repository and network. To use the project’s Maven configuration, inspect `server/.mvn/settings.xml` and pass it with `-s` for that build. After dependencies resolve, rerun the original development command and read the backend log.

### Check the Java version {#java-version}

Run `java -version` and check the Java path Maven reports. Backend development uses Java 21. For a class file version error, select the correct JDK in the development terminal and rebuild. For a port conflict, identify the listener and its purpose. [Port troubleshooting](#config-and-ports)
