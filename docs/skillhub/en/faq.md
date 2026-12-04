---
description: "Find answers and detailed guides for skills, accounts, publication, scanning, and deployment."
outline: 2
---

# FAQ

Use the questions to find a short answer and the detailed guide. See the [API reference](./guide/api-reference.html) for service APIs.

## Product and skills

### Q: What is the difference between SkillHub and ClawHub?

SkillHub provides a self-hosted registry with access control, publication review, and scanning. [Compatible API scope](./guide/api-reference.html#api-families)

### Q: How do I use the CLI tool to manage skill packages?

Check the registry, CLI identity, and installation target. Search, install a pinned version, or submit a package as needed. [Quick start](./quickstart.html) · [CLI reference](./guide/cli.html)

### Q: Does it support multi-tenancy?

Namespaces provide logical isolation. Deploy separate instances when independent infrastructure is required. [Permissions and visibility](./guide/access-and-visibility.html)

### Q: How do I search for or operate on a skill package within a specific namespace?

Use the namespace filter in the market and a full coordinate in the CLI. Search results depend on the current account’s access. [Find and install skills](./guide/skill-discovery.html)

### Q: Can a skill have a Chinese name?

Display names can use Chinese. Installation slugs follow the coordinate validation rules. [Display name and identifier](./guide/skill-publish.html)

### Q: Can unreviewed skills be downloaded?

Public distribution uses installable, published versions. Preview access for authors or reviewers depends on the version and resource policy. [States and download eligibility](./guide/resource-states.html)

### Q: Is there a server version requirement for using the CLI (publish / download, etc.)?

Check the client version and instance capability for the command. Suite installation requires server capability `skill-suite-v1`. [CLI reference](./guide/cli.html)

### Q: Can SkillHub be used to distribute Plugins?

The registry distributes skill packages and Suites. Plugin installation has a separate contract. [Registry resources and versions](./guide/registry-concepts.html)

### Q: How do I install multiple skills in bulk?

Install a Suite to pin a set of member versions. Use CLI sync for a team workspace. Install unrelated skills individually. [Install a Suite](./guide/skill-suites.html) · [CLI sync](./guide/cli.html)

### Q: Where do I submit a saved Skill Suite draft for review, and why is the button missing or disabled?

Open the publication checklist for a Suite version the account can manage. Check the version state, entry skill, and pinned members. [Suite submission checks](./guide/skill-suites.html#suite-submission-checks)

### Q: Does a Suite overview become a callable skill after installation?

Installation delivers directories for the pinned members. Use the designated entry skill in the target Agent and verify the result there. [Use a Suite after installation](./guide/skill-suites.html)

## Accounts and permissions

### Q: What authentication methods are supported?

The instance supports local accounts and the OAuth providers configured by its operator. Check its sign-in page or methods endpoint. [Sign-in methods](./guide/account-access.html)

### Q: Why can't administrators (admin) and regular users create namespaces?

Confirm that the account has the platform role `SKILL_ADMIN` or `SUPER_ADMIN`. If the role qualifies, check name validation and the response error. [Create a team namespace](./guide/namespace.html)

### Q: After deployment, I enter the correct username and password but get redirected back to the login page?

Check the sign-in response and the next identity request. If that request fails after sign-in, inspect the cookie, proxy, and session store. [Session troubleshooting](./guide/troubleshooting.html#login-session)

### Q: How do I change the admin password? Why don't my config changes take effect?

The bootstrap password applies when creating the local credential. Change or reset the password for an existing account. [Accounts and access tokens](./guide/account-access.html#bootstrap-and-sso)

### Q: Is an email verification code required to change / reset a password?

Password reset uses a code sent by email. A signed-in account with the current password can change it directly. [Change or reset a password](./guide/account-access.html)

### Q: How do I hide or remove third-party SSO login options on the login page?

Remove the unused OAuth provider from the deployment configuration and verify the result through the methods endpoint. [OAuth configuration](./guide/account-access.html#bootstrap-and-sso)

### Q: How does an account created through OAuth (GitHub / GitLab, etc.) get admin rights?

A qualifying first external sign-in can receive a role through a verified email rule. An authorized administrator assigns roles to existing accounts. [External account roles](./guide/account-access.html#external-role-grants)

## Publishing and scanning

### Q: Is there a size limit for skill packages?

The application package limit defaults to 100 MiB. The proxy, multipart request, and scanner can have separate limits. [Package and identifier limits](./guide/skill-publish.html#package-limits)

### Q: Can skills still be uploaded or published with scanning disabled?

Standard public and namespace-only uploads require scanning. Private uploads and visibility changes for existing versions have separate conditions. [Scanning and publication](./guide/scanner.html)

### Q: Is SkillHub's security scanning (Skill Scanner) developed in-house by iFLYTEK? What license does it use?

SkillHub orchestrates scans and stores reports. The image includes Cisco’s scanner package and integrates over HTTP. [Scanner protocol and version](./guide/scanner.html#scanner-runtime)

### Q: Which version of cisco-ai-skill-scanner does SkillHub use?

Check the scanner dependency in the image build manifest for the target release. [Scanner protocol and version](./guide/scanner.html#scanner-runtime)

### Q: Should the Scanner use upload mode or local mode?

Repository deployments use upload mode by default. Local mode requires both services to access the shared mount at the same path. [Scanner deployment modes](./guide/scanner.html#scanner-runtime)

### Q: Does “No high-risk findings” mean that a security scan returned no findings?

Reports with no high-risk findings can contain lower-severity findings. Review the details for the specific version. [Read scan reports](./guide/scanner.html)

### Q: How should I roll out the Scanner 2.1.0 upgrade?

Upgrade to compatible Server instances, drain scans on the old servers, and then upgrade Scanner. Verify health and a real scan after the change. [Scanner upgrade](./guide/scanner.html#scanner-runtime)

### Q: How do I troubleshoot a `registry returned 400` error from `skillhub publish` (CLI)?

Record the response error and request ID. Check the package, name, target namespace, and version for the reported error. Submit again after resolving it. [Publishing errors](./guide/skill-publish.html#publish-errors)

### Q: What directory structure does a skill package require?

The ZIP root needs a `SKILL.md` with `name` and `description`. [Package structure](./guide/skill-publish.html)

### Q: Can a skill package contain API keys, tokens or other credentials?

Remove real credentials before publishing. The skill instructions can list environment variable names. The runtime supplies their values. [Package and identifier limits](./guide/skill-publish.html#package-limits)

### Q: Publishing fails with "package validation failed / malformed input" — what do I do?

Identify whether the failure comes from ZIP filename decoding, text content, or metadata validation. Repack using UTF-8 filename encoding. [Publishing errors](./guide/skill-publish.html#publish-errors)

### Q: How many files can a skill package contain? What if I hit the file-count limit?

The default limit is 100 package files. Remove unrelated files, then check the limit supported by the target deployment. [Package limits](./guide/skill-publish.html#package-limits)

## Deployment and operations

### Q: How do I back up data?

Back up the database, package storage, and deployment configuration in one consistent window. Verify sign-in and pinned installation in a separate instance after restore. [Backup and upgrade](./guide/deployment.html)

### Q: How do I configure HTTPS?

Configure TLS at the external proxy and forward to the Web port. Set the public URL, then verify sign-in and the session cookie on the final hostname. [TLS and public address](./guide/troubleshooting.html#login-session)

### Q: How do I monitor SkillHub?

Use the health endpoint and request IDs to distinguish service failures from request errors. Configure metrics for the selected deployment method. [Health checks](./guide/troubleshooting.html#health-and-version)

### Q: How do I upgrade SkillHub?

Back up and upgrade using the existing deployment method. Verify migrations, sign-in, and package reads and writes. Check database migration compatibility before rollback. [Upgrade workflow](./guide/deployment.html)

### Q: What is the recommended deployment method? Can I pull the images and deploy manually?

Choose release Compose, Kustomize, or Helm for the instance. Each method identifies its dependencies, configuration files, and verification steps. [Deployment options](./guide/deployment-options.html)

### Q: What Kubernetes version does the Kubernetes deployment require?

The repository Kubernetes guide lists 1.24+ as a prerequisite. Also check the StorageClass, images, and Ingress requirements. [Kubernetes prerequisites](./guide/kubernetes.html)

### Q: Which PostgreSQL versions does SkillHub support?

Check deployment defaults, tested versions, and major-version migration separately. [PostgreSQL selection](./guide/deployment.html#database-and-storage)

### Q: Does SkillHub support MySQL?

The application database configuration and migrations target PostgreSQL. [Database and storage](./guide/deployment.html#database-and-storage)

### Q: How do I check the SkillHub version? How do I customize it (e.g. change the logo)?

Inspect the running container’s image and version label. For the CLI, run `skillhub version`. Base source customizations on the deployed version. [Identify the running version](./guide/troubleshooting.html#health-and-version)

### Q: The page loads, but the login / register APIs return 502?

Check whether the Server behind the Web proxy is ready. Inspect startup errors, the upstream address, and the container network. [Troubleshoot API 502](./guide/troubleshooting.html#api-502)

### Q: Why doesn't my configuration change take effect?

Check the existing instance’s runtime directory and environment file. Container environment values update after the affected service is recreated. [Configuration and ports](./guide/troubleshooting.html#config-and-ports)

### Q: Startup fails with `bind: address already in use` (port 80 is taken). What should I do?

Identify the host listener, then choose an available port and check the public URL. [Configuration and ports](./guide/troubleshooting.html#config-and-ports)

### Q: What external dependencies does SkillHub require at runtime?

The application needs PostgreSQL, Redis, and local or S3-compatible package storage. Configure components such as Scanner for the publication workflow. [Database and storage](./guide/deployment.html#database-and-storage)

### Q: What should I do when PostgreSQL reports `operation not permitted` while writing `postmaster.pid` or `pg_wal`?

Check the actual PGDATA mount, image user, and filesystem write access. Back up data and verify the restore location before changes. [Troubleshoot database volumes](./guide/troubleshooting.html#postgres-volume)

## Development and support

### Q: What should I do if I encounter issues?

Identify the failing layer and record the actual version and request ID. Include a redacted error and the smallest reproducible case. [Troubleshooting](./guide/troubleshooting.html) · [GitHub Issues](https://github.com/iflytek/skillhub/issues)

### Q: What should I do if local development fails to start?

From the repository root, check the JDK, dependency download, ports, and backend logs. [Troubleshoot local development startup](./guide/troubleshooting.html#local-development)

#### 1. Maven dependency download failed (network timeout)

[See the troubleshooting steps](./guide/troubleshooting.html#maven-download)

#### 2. Java version mismatch

[See the troubleshooting steps](./guide/troubleshooting.html#java-version)

#### 3. Port already in use

[See the troubleshooting steps](./guide/troubleshooting.html#config-and-ports)

#### 4. View detailed logs

[See the troubleshooting steps](./guide/troubleshooting.html#local-development)
