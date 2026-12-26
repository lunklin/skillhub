# CHEERY security overlay

`compose.cheery-security.yml` adds the private-deployment security baseline to an existing
release Compose stack. Preserve every existing deployment overlay and load this file last;
validate the resulting Compose configuration before recreating any affected service. For
example, use the actual project name and all existing deployment files:

```sh
docker compose --env-file .env.release -f compose.release.yml \
  -f <existing-deployment-overlay.yml> -f compose.cheery-security.yml \
  -p <existing-project-name> config --quiet
```

The overlay disables external built-in Skill initialization and external scanner engines,
keeps the local scanner and behavioral analyzer enabled, and disables business event export and
tracing. Since the 2026-12-26 upstream sync it also pins the upstream features that call outside
services to off: the server model connection and task discovery (`SKILLHUB_AI_*`,
`SKILLHUB_DISCOVERY_ENABLED`), every enterprise sign-in protocol and directory sync, and the web
analytics collector and relay (`SKILLHUB_WEB_ANALYTICS_*`). Turning any of them on is a separate
owner decision. It does not change the storage provider, local analytics,
credentials, volumes or listening addresses. It does not prevent outbound network traffic:
separate egress controls and an audit are required. If existing files or the runtime use a
different topology, verify their effective settings and preserve them before applying changes.

The overlay sets `SKILLHUB_NOTIFICATION_EMAIL_ENABLED=false` to initialize the platform email
switch to off when the database has no notification email settings. If settings already exist,
the saved switch state persists when you apply the overlay or restart the service. On an existing
site, go to **系统配置 → 通知与维护 → 邮件配置** and check the switch in **业务邮件通知**.
To disable business email notifications, turn off **启用业务邮件通知** and click **保存邮件设置**.
See the [notification email guide](../notification-email.md) for details.

The Fork guide is packaged as `@global/skillhub-cli` version `2.0.3-cheery.1`.
The Fork startup manifest omits the upstream 2.0.2 helper because its instructions select the public registry. Existing installations retain their versions. Build the Fork package with `make build-builtin-skills`, verify its SHA-256 in `builtin-skills/dist/artifacts.json`, and approve it for the internal registry before offering persistent Agent setup.
