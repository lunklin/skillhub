---
description: "Configure, verify, upgrade, or disable frontend analytics while preserving business settings and analytics data."
---

<a id="detailed-setup-chinese"></a>

# Set up frontend analytics

<a id="_1-默认关闭-按需开启"></a>

## 1. Choose when to enable collection

Frontend analytics is off by default. Without configuration, Web loads no collector module or SDK and sends no analytics requests. Docker Compose and Helm ship adapters for Umami 3.4.1 and DataFinder. SkillHub can use an existing platform or run a separate Umami stack. The operator approves consent, retention, and platform access. Events record an attempted action. See the [event and privacy contract](./frontend-analytics-reference.html).

<a id="_2-复用已有-umami"></a>

## 2. Connect an existing Umami instance

Use a Web image that contains the analytics adapter. In Umami, create a site and copy its public website UUID. Verify that the Web container can resolve the collector’s HTTP or HTTPS origin. For HTTPS, the system CA bundle must trust the certificate. For a private CA, configure trust under the deployment’s policy.

Add the following values to the protected release environment file. Use the site’s own UUID. The JSON stays on one line. The single quotes are Compose dotenv syntax.

```dotenv
SKILLHUB_WEB_ANALYTICS_CONFIG='{"enabled":true,"adapter":"umami","consent":"granted","adapterConfig":{"websiteId":"4398de8e-40df-4483-9eea-ed213643525f"}}'
SKILLHUB_WEB_ANALYTICS_UPSTREAM=https://stats.example.com
```

`granted` records the operator’s authorization. Use initial `denied` when collecting individual consent, and call the interface in section 5 after authorization. SkillHub supplies the interface. The deployment supplies the consent UI.

Run from the repository root with the instance’s existing release setup. Preserve database, storage, and authentication configuration.

```sh
make validate-release-config
docker compose --env-file .env.release -f compose.release.yml config --quiet
docker compose --env-file .env.release -f compose.release.yml up -d --no-deps --force-recreate web
docker compose --env-file .env.release -f compose.release.yml logs --tail=100 web
```

Use quiet Compose validation to keep secrets out of shared output. Web generates the same-origin routes `/_skillhub-analytics/script.js` and `/_skillhub-analytics/api/send`. Unregistered collector paths return 404. The proxy resolves DNS on request. Invalid analytics configuration disables collection, and the `[analytics]` log identifies fields without their values. Retain the existing API upstream, proxy, TLS, and CSP settings. The Web upload limit remains 100 MiB.

For direct Docker, pass the two values with the Web container’s `--env-file` in raw `KEY=value` format. Keep the original API upstream and omit the Compose dotenv quotes around JSON.

<a id="_2-1-接入-datafinder-火山引擎增长分析"></a>

## 2.1 Connect DataFinder

Create a platform application. In its Web SDK setup, find the numeric `app_id` and collection domain. Use its origin without the `/list` path. Check DNS, network access, and the HTTPS certificate from Web.

Replace the Umami settings with the following. Use the application’s own ID in place of `123456`.

```dotenv
SKILLHUB_WEB_ANALYTICS_CONFIG='{"enabled":true,"adapter":"datafinder","consent":"granted","adapterConfig":{"appId":123456,"product":"skillhub"}}'
SKILLHUB_WEB_ANALYTICS_UPSTREAM=https://collector.example.com
```

Recreate Web using section 2. The adapter sends a POST to the same-origin `/_skillhub-analytics/list` route with the deployed base path. The browser receives no collection origin. The proxy retains the browser User-Agent. The adapter uses fetch without a vendor SDK.

For Helm, keep the production values file and add the following fields. Apply them as in section 4.

```yaml
web:
  analytics:
    config: '{"enabled":true,"adapter":"datafinder","consent":"granted","adapterConfig":{"appId":123456,"product":"skillhub"}}'
    upstream: https://collector.example.com
```

`appId` accepts an integer from 1 to 2147483647. The optional `product` defaults to `skillhub`. It starts with a lowercase letter and contains at most 32 lowercase letters, digits, or underscores. The adapter accepts only these fields. Keep the App Key in its server-side integration.

1. Open a new page and check that the application mounts before the analytics module. A configured action sends a single batch containing one event. Check that `events[0].event` preserves the dotted ID and `params` is a JSON string containing the event type.
2. Check `header.app_id` and the static `header.custom.product` and `header.custom.module` fields. The module is a route template such as `/space/$namespace/$slug`. Unmatched routes use `other`.
3. Check that the response has `e:0` and `sc:1`, then verify the event in the selected platform application.
4. Call `stop()` and verify later actions send no events. In a new disabled or denied page, check that the analytics module is absent. A denied page can start after explicit authorization.

| Symptom | Check |
| --- | --- |
| 400 `UserAgent is not allowed` | Verify in a real browser and check whether another proxy changed the User-Agent |
| HTTP 200 with `sc:0` | Inspect the application, event array and `params` string. An empty array also gives `sc:0` |
| 502 or timeout | Check collector DNS, network, and certificate trust |
| Configuration disabled | Check the app ID, product, and extra fields. Consult field-only logs |
| Events missing in the platform | Check the application, time range, rules, consent, and `e` and `sc` |

DataFinder uses one random UUID v4 for `user_unique_id` and `web_id`. It uses `crypto.randomUUID` where available and `crypto.getRandomValues` as a fallback. Persistent storage uses `skillhub.analytics.datafinder.browser-id` in localStorage. Clearing it rotates the stored ID. If storage is unavailable, the ID lasts for the current page. It has no SkillHub account association. Evaluate browser identification and transport metadata under the privacy rules in section 8. Each send has a three-second deadline and no retry or durable event storage.

<a id="_3-一键脚本-新建独立-umami"></a>

## 3. Start independent Umami with the runtime script

Choose a reviewed tag or commit that contains the feature. Pin the source ref and matching image tag separately. Keep those settings in the shell for subsequent commands.

The installer fetches its core Compose and environment templates, the Web analytics overlay when enabled, and the independent Umami manifest when requested. The runtime directory comes from `--home`. The current installer’s default `--aliyun` mode uses OSS for the three core files and `gh-proxy.org` for the two analytics manifests. The ref selects the analytics files, defaults to `main`, and can be cached by the proxy. GitHub raw and explicit `SKILLHUB_RAW_BASE` retain their fetch behavior. Failed, empty, or obviously invalid downloads leave the original file in place. Verify the actual script and files before applying a production upgrade.

```sh
export SKILLHUB_REF="<reviewed-tag-or-commit>"
export SKILLHUB_VERSION="<matching-release-tag>"
curl -fsSL "https://raw.githubusercontent.com/iflytek/skillhub/$SKILLHUB_REF/scripts/runtime.sh" -o runtime.sh
sh runtime.sh up --home "$HOME/skillhub-runtime"
sh runtime.sh analytics-up --home "$HOME/skillhub-runtime"
```

The first `analytics-up` creates a protected `analytics/.env` with random database and application secrets, an external network, and the independent Compose project. PostgreSQL has its own data volume. The admin UI binds to `127.0.0.1:8300` by default. Use SSH forwarding for a remote host. Change `UMAMI_ADMIN_PORT` in `analytics/.env` and rerun `analytics-up` if the endpoint needs a different port.

For multiple instances, set distinct `SKILLHUB_ANALYTICS_PROJECT` and `SKILLHUB_ANALYTICS_NETWORK` values in each release environment before the first `analytics-up`. The persisted analytics environment then owns both identifiers. To recover a legacy environment without identifiers, restore the original release configuration or identify the real project and network before adding them. Use `docker compose ls --all` and inspect the corresponding Umami container’s network. Changing identifiers does not migrate an existing volume.

Open `http://127.0.0.1:8300` and sign in to the new Umami instance with its initial `admin` account and default password `umami`. Change the password immediately. Sign in again, create a website, and copy its UUID. Replace the sample in the following command. Keep admin credentials out of Web configuration.

```sh
sh runtime.sh analytics-enable --home "$HOME/skillhub-runtime" --website-id "<website-uuid>"
```

`analytics-enable` writes granted configuration and the internal origin `http://umami:3000` and recreates Web. Run it only once the policy authorizes collection. For per-user consent, use section 2 with denied configuration and the interface in section 5. Web and Umami share the analytics network. The business backend and database remain on their own network. The runtime script preserves the Web network overlay on later updates.

Use `analytics-up`, `analytics-down`, and `analytics-pull` for the analytics project. `analytics-down` stops services and keeps credentials and volumes. SkillHub’s `down` leaves Umami running. `clean` removes generated SkillHub runtime files and retains the independent analytics directory and volumes when present. Back up the original business settings, `analytics/.env`, and the database before cleanup. Restore the business configuration before recreating SkillHub.

<a id="_3-1-一键脚本-接入已有统计平台"></a>

## 3.1 Connect an existing platform with the runtime script

With an existing Umami platform, create a site, copy its UUID, and check network and CA trust. Then connect Web to its origin.

```sh
sh runtime.sh analytics-enable --home "$HOME/skillhub-runtime" \
  --website-id "<website-uuid>" --upstream https://stats.example.com
```

For an existing DataFinder platform, use its numeric app ID and collection origin.

```sh
sh runtime.sh analytics-enable --home "$HOME/skillhub-runtime" \
  --adapter datafinder --app-id 123456 --upstream https://collector.example.com
```

Both commands immediately set `consent=granted`. For individual consent, use sections 2 and 5. Neither existing-platform path starts analytics services or creates a shared network. Run `sh runtime.sh analytics-disable --home "$HOME/skillhub-runtime"` to disable collection and recreate Web. The provider keeps running.

<a id="_4-helm-独立统计部署单元"></a>

## 4. Configure a separate platform with Helm

Run commands from the repository root at the reviewed release. The SkillHub Chart uses an existing collector. For a self-hosted Umami instance, the repository provides a separate manifest for the `stats` namespace with PVCs. Generate separate random secrets of at least 32 bytes and store them in protected files. URI-encode special characters in the database URL password. The Secret and storage belong to this separate deployment.

```sh
kubectl create namespace stats
# Create db-password, app-secret, and database-url in a protected directory.
# Set database-url to postgresql://umami:<db-password>@umami-postgres.stats.svc.cluster.local:5432/umami
kubectl -n stats create secret generic umami-credentials \
  --from-file=db-password=./db-password \
  --from-file=app-secret=./app-secret \
  --from-file=database-url=./database-url
kubectl apply -f deploy/k8s/analytics-umami/umami.yaml
kubectl -n stats rollout status deployment/umami-postgres
kubectl -n stats rollout status deployment/umami
kubectl -n stats port-forward svc/umami 8300:3000
```

Use port forwarding to open `http://127.0.0.1:8300`. Change the initial password, create a site, and obtain its UUID. Back up the existing database and follow the database migration procedure before changing its major version. Preserve PVCs when replacing deployments.

For an existing SkillHub release, keep the production values and Secret references. Use the actual website UUID and collector origin. A Kubernetes service origin uses the full DNS name because the Web proxy resolver does not append the Pod’s search suffixes.

```yaml
web:
  analytics:
    config: '{"enabled":true,"adapter":"umami","consent":"granted","adapterConfig":{"websiteId":"4398de8e-40df-4483-9eea-ed213643525f"}}'
    upstream: http://umami.stats.svc.cluster.local:3000
```

```sh
helm lint --strict charts/skillhub -f values-production.yaml
helm upgrade skillhub ./charts/skillhub -n skillhub --reuse-values -f values-production.yaml
kubectl -n skillhub rollout status deployment/skillhub-web
kubectl -n skillhub logs deployment/skillhub-web --tail=100
```

The commands use the default release and deployment names. Replace them for the target installation. `helm upgrade --reuse-values` combines current release values with the supplied overrides. Use the instance’s production values. Analytics values reach the `<release>-web-analytics` ConfigMap and normally roll Web only. The first upgrade from an older chart that generated app secrets can also roll the backend to correct the checksum while preserving credentials. Plan for that rollout.

<a id="_5-字段、规则和动态授权"></a>

## 5. Configure fields, rules, and consent

| Field | Contract |
| --- | --- |
| `enabled` | Boolean, default false. `start()` respects the flag |
| `adapter` | Registered name `umami` or `datafinder` |
| `consent` | `denied` or `granted`, default `denied` |
| `rules` | Optional replacement map. Omission uses the 12 default rules. An empty map sends no intents |
| `adapterConfig` | Public config specific to the adapter |

The JSON limit is 64 KiB and 32 levels. Duplicate keys and invalid platform fields fail closed for collection. Invalid rule entries are skipped as specified by `resolveRules`. Logs identify fields and omit raw values. The upstream is an HTTP or HTTPS origin without credentials, path, query, fragment, whitespace, or trailing slash. It remains private to Web.

| Default ID | Type |
| --- | --- |
| search.query.submit | submit |
| skill.card.open | card |
| suite.card.open | card |
| skill.download.request | click |
| skill.file.download | click |
| skill.command.copy | click |
| skill.prompt.copy | click |
| skill.publish.request | click |
| skill.publish.confirm | click |
| skill.publish.cancel | click |
| skill.delete.confirm | click |
| skill.delete.cancel | click |

For an explicit map, merge the fields below into the approved full configuration to observe only search and home navigation. Include any defaults that should stay enabled.

```json
{"rules":{"search.query.submit":"submit","navigation.home.open":"click"}}
```

IDs match `^[a-z]+(?:\.[a-z]+){2,}$`. Use static action categories. `click` applies to ordinary buttons and links. `submit` applies to forms. `card` applies to a DIV with link semantics and existing keyboard handlers. Selection, file choice, dropping, and cropping have separate boundaries. A loaded detail marker does not count as a pageview.

The interface becomes available after mounting. A consent component can call it on the current page.

```js
window.skillhubAnalytics.stop()
// Start again after obtaining consent.
await window.skillhubAnalytics.start()
```

`start()` grants consent for the current page and installs observation once. `stop()` cancels pending work and prevents later dispatch. Already dispatched fetches can finish. Stop before changing rules. Recreate Web after changing the environment, then refresh existing pages.

<a id="_6-根路径、子路径与验收"></a>

## 6. Verify root and subpath deployments

Use the three matching settings for a subpath installation. Adjust the host and prefix for the actual instance.

```dotenv
SKILLHUB_WEB_BASE_PATH=/skillhub/
SKILLHUB_WEB_API_BASE_URL=/skillhub
SKILLHUB_PUBLIC_BASE_URL=https://skills.example.com/skillhub
```

The browser adds the base path to `/_skillhub-analytics/`, and Web removes it once. Reserve that prefix for analytics. Use the deployment’s existing CSP for approved scripts and connections. Leave collection disabled if the policy cannot authorize the routes.

Use the actual origin and base path to check routes. The sample uses the local root deployment.

```sh
curl -i http://localhost/runtime-config.js
curl -i http://localhost/_skillhub-analytics/script.js
curl -i http://localhost/_skillhub-analytics/api/websites
```

1. Check that runtime configuration uses `no-store` and retains existing API and auth settings. Check that it omits the upstream. On a granted Umami deployment, the script returns JavaScript and the unregistered route returns 404.
2. Check Network in a fresh browser page. The app mounts first. Search by click and Enter. Each action produces one configured send. For Umami, the JSON is `{type:'event',payload:{website,name,data:{event}}}`, with `name` equal to `search.query.submit` and `event` equal to `submit`. Check the platform for records.
3. Stop and verify that later actions still work with no sends. Repeat after restarting. With a disabled or denied new page, verify that the module, SDK, and sends are absent.
4. In an isolated environment, stop the collector or use an unreachable test origin. Verify Web health and normal login, search, cards, and downloads. Test a valid upload larger than 1 MiB at both root and subpath.

<a id="_7-排查、升级和关闭"></a>

## 7. Troubleshoot, upgrade, or disable collection

| Observation | Check |
| --- | --- |
| Module or events missing | Check the flag, consent, container recreation, and whether the page is new |
| Configuration rejected | Read the field-only `[analytics]` message. Check JSON, booleans, and the UUID or app ID |
| Script 502 | Check Web-to-collector network, DNS, and certificate trust |
| SDK failed and sends stopped | Recover the platform, then use a new page or stop and restart |
| A module returns HTML | Check the release, base path, and deployed routes |
| CSP blocks a request | Use the deployment’s existing approval mechanism for the route |
| `Website not found` | Compare the configured UUID to the site in the target Umami instance |
| Clicks missing | Check action rules, supported elements, the Umami 50-character limit, and dropped requests |
| Upload returns 413 | Check limits along the normal Web proxy chain |

Back up `.env.release`, `analytics/.env`, and the databases before upgrades. Download the target installer and set the matching ref and image tag. Pulling images stages them. Run the appropriate up command to replace the running service. Compare the [action manifest](https://github.com/iflytek/skillhub/blob/main/docs/frontend-analytics-manifest.json) between versions. Existing IDs keep their meaning. New IDs do not automatically join default collection. Recheck the actual payload, stop behavior, concurrency, and both path modes after an SDK upgrade. Match the Web configuration to the image on rollback.

For persistent disablement, use `analytics-disable`, clear the manual Compose config or set `enabled:false`, or clear or disable `web.analytics.config` in the Helm values. Recreate Web. New pages should send no events. Old pages need refresh, closure, or an explicit stop from the consent component. Emergency receiver-side blocking prevents later receipt. It cannot recall an in-flight request.

Stop only independent analytics services when needed. Keep project credentials and data unless removal is explicitly intended.

```sh
sh runtime.sh analytics-down --home "$HOME/skillhub-runtime"
```

For a separate Helm-managed collector, scale its Deployment down in its analytics namespace and keep the PVC. Restore the replica count to resume. For data retirement, back up and identify the independent analytics volume before any deletion.

<a id="_8-隐私和自定义开发边界"></a>

## 8. Privacy and custom adapters

The helper observes static action IDs and event types. DataFinder’s browser ID and route templates follow section 2.1. Umami’s SDK reads page title, URL, referrer, and its localStorage switch before payload filtering. Transport metadata such as IP, User-Agent, and Origin can reach the platform. Umami also receives website ID, actual hostname, and session cache headers. Web strips Cookie, Authorization, and Referer from the collector request, and hides Set-Cookie. Browser-to-Web logs and provider retention need their own review.

Umami can derive browser, OS, device, location, and session information from transport metadata. In pinned 3.4.1, a missing URL gives empty path and query and the fallback hostname localhost. While the SDK loads, at most 20 intents wait in memory for three seconds. Excess, timeout, failure, or stop discards them. Ready requests run independently and have no persistent queue or retry. Use a single Umami tracker. On SDK upgrades, recheck stop at the dispatch boundary.

Custom adapters require code and deployment review. Register a factory and config validation under `web/src/features/analytics/adapters/`. Validate the configuration and add the exact proxy routes in Web startup code. Check cancellation before creating the SDK, and filter the final payload. Reuse `skillhub-intents.mjs`. Keep business components vendor-neutral. For new action IDs, review the manifest diff from `node web/scripts/analytics-manifest.mjs --write`. Run the frontend analytics tests and `python3 scripts/tests/web-analytics-test.py`.
