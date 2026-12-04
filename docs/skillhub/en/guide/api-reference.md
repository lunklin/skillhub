---
description: "Look up common identity, skill read, publication, and administration APIs and their response conventions."
---

# API reference

This page lists common endpoints and response conventions. Paths are relative to the instance URL, including its deployment subpath. Braces mark request parameters in the paths below. If the instance exposes `/v3/api-docs`, use its OpenAPI document to confirm paths, parameters, and response models.

## Choose an API family {#api-families}

| API family | Purpose and entry point |
| --- | --- |
| Native API | `/api/v1` for registry integrations that read skills, download packages, or call supported publication operations |
| CLI API | `/api/cli/v1` for native CLI identity, search, and installation. See the [CLI authentication OpenAPI](https://github.com/iflytek/skillhub/blob/main/docs/api/authentication.openapi.yaml) |
| Web API | `/api/web` for browser calls. Write requests use a browser session and the applicable CSRF check |
| ClawHub compatibility API | Search, resolve, and download use `/api/v1/search`, `/api/v1/resolve`, and `/api/v1/download`. See the [ClawHub integration contract](https://github.com/iflytek/skillhub/blob/main/docs/openclaw-integration.md) for parameters and responses |

[Route access and token scopes](https://github.com/iflytek/skillhub/blob/main/server/skillhub-auth/src/main/java/com/iflytek/skillhub/auth/policy/RouteSecurityPolicyRegistry.java)

## Identity and skill reads {#skill-reads}

| Method and path | Input and result |
| --- | --- |
| `GET /api/v1/auth/methods` | Public list of configured sign-in methods |
| `GET /api/cli/v1/auth/whoami` | Current CLI identity. Requires a valid Bearer credential or web session |
| `GET /api/cli/v1/skills/search` | Parameters `q` and `limit`. Returns visible, installable search results for the caller |
| `GET /api/v1/skills/{namespace}/{slug}/resolve` | Use `version` for an exact version or `tag` for a tag. Returns `versionId`, the resolved version, `fingerprint`, and `downloadUrl` |
| `GET /api/v1/skills/{namespace}/{slug}/versions/{version}` | Details and version ID for the selected version. Maintainers can read unpublished previews when authorized |
| `GET /api/v1/skills/{namespace}/{slug}/versions/{version}/download` | Download an exact version under the caller’s permissions. Returns a ZIP or a 302 redirect to object storage |

Under the CLI authentication contract, a Bearer credential takes precedence over the session. An invalid Bearer credential returns 401. Without Bearer, the route uses the current session or permitted anonymous access. Resource access still depends on visibility and version state. [CLI authentication contract](https://github.com/iflytek/skillhub/blob/main/docs/api/authentication.openapi.yaml)

Native resolution rejects a request containing both `version` and `tag`. A request with only `hash` attempts to match a published version and can return the latest version if there is no match. When an exact fingerprint is required, check `matched` and `fingerprint`. Download the resolved version. Keep authentication headers scoped to their host when following a redirect. [Skill API controller](https://github.com/iflytek/skillhub/blob/main/server/skillhub-app/src/main/java/com/iflytek/skillhub/controller/portal/SkillController.java) · [Runtime guide](./runtime-integration.html)

## Publication and administration {#management-apis}

| Operation | Entry point and access |
| --- | --- |
| Submit a skill package | `POST /api/v1/skills/{namespace}/publish` accepts a multipart package under the publication rules for the target namespace. [Publication guide](./skill-publish.html) |
| Create an authoring draft | `POST /api/v1/authoring/drafts` uses a web session and CSRF token. See the [authoring guide](./skill-publish.html) for listing drafts, editing files, and running validation |
| Request a Suite install plan | `POST /api/v1/suites/{namespace}/{slug}/install-plan` accepts optional `version` and `Idempotency-Key`. The plan pins members and checks the caller’s access. [Skill Suites](./skill-suites.html) |
| Configure sync and inspect sources | Use the platform or TEAM endpoints for the appropriate role. [GitHub sync administration contract](https://github.com/iflytek/skillhub/blob/main/docs/api/github-sync-admin.md) |
| Java-to-Go sync protocol | `/internal/github-sync/v1` requires a separate service identity. [Java-to-Go OpenAPI](https://github.com/iflytek/skillhub/blob/main/docs/api/github-sync-internal.openapi.yaml) |

## Responses and errors {#api-responses}

Native JSON responses have `code`, `msg`, `data`, `timestamp`, and `requestId`. A successful operation has `code` equal to `0`. Some errors also include `errorCode` and `errorArgs`. Downloads and compatibility endpoints return content under their own contracts.

| Observation | Caller action |
| --- | --- |
| 401 | Check the credential’s registry, expiry, and current identity |
| 403 or unavailable resource | Check the role, action scope, namespace, and resource visibility |
| 400 | Read the stable error code and parameters. An unavailable exact version can return this status |
| 429 | Reduce the request rate and retry according to the response and operation |
| Server error | Retain the time, status, and `requestId`. Remove tokens, cookies, and signed URLs before sharing logs |

[Response model](https://github.com/iflytek/skillhub/blob/main/server/skillhub-app/src/main/java/com/iflytek/skillhub/dto/ApiResponse.java) · [Deployment troubleshooting](./troubleshooting.html)
