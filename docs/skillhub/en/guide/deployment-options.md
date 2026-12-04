---
description: "Compare single-server Compose, Kustomize, and Helm, and verify the deployment through the selected path."
---

# Choose a deployment method

Users with an existing registry can sign in and [install skills](../quickstart.html). This page is for operators setting up, upgrading, or restoring an instance.

| Scenario | Method | Configuration source |
| --- | --- | --- |
| Self-host on a single server | [Docker Compose](./deployment.html) | The release manifest `compose.release.yml` and the instance's `.env.release`. The installation script prepares a runtime directory |
| Manage Kubernetes with repository manifests | [Kustomize](./kubernetes.html) | The base manifests and selected overlay under `deploy/k8s/`, with a separate Secret |
| Manage Kubernetes with a chart | [Helm](https://github.com/iflytek/skillhub/blob/main/charts/skillhub/README.md) | Values and Secrets for the chart under `charts/skillhub/`. Use the values for the target chart version |
| Develop or test containers | [Development handbook](https://github.com/iflytek/skillhub/blob/main/docs/dev-workflow.md) | `make dev-all` for development and `make staging` for container testing |

Kustomize and Helm each create application resources. Choose one method for an instance. Before an upgrade, record the current method, image versions, configuration, and persistent storage locations. Use the same method to apply the upgrade.

## Verify the deployment

1. Prepare PostgreSQL, Redis, and package storage. Create or connect each dependency as required by the selected method. Before an upgrade, retain recoverable backups of the database and packages.
2. Check the public address, proxy, and sign-in method. After startup, check web and API health. Then verify sign-in using the actual address.
3. Use a test skill to verify upload, scanning, review, and pinned installation. After a restart, verify the resource and installation path again. For Kubernetes, render manifests to check resource configuration. Verify Pod readiness and application reads and writes on the target cluster.
4. Check the [security scanning](./scanner.html) requirements for the publication workflow. If the instance needs [avatar machine moderation](./avatar-moderation-configuration.html) or [frontend analytics](./frontend-analytics.html), follow its configuration and verification guide.

See the [release Compose manifest](https://github.com/iflytek/skillhub/blob/main/compose.release.yml), [Kustomize handbook](https://github.com/iflytek/skillhub/blob/main/deploy/k8s/README.md), and [Helm chart](https://github.com/iflytek/skillhub/blob/main/charts/skillhub/README.md) for configuration.
