---
description: "查询常用身份、技能读取、发布与管理接口，以及响应和错误约定。"
---

# 接口参考

本页列出常用接口的入口及响应约定。路径相对于实例实际地址，包含部署所需的子路径。以下路径中的花括号表示请求参数。实例开放 `/v3/api-docs` 时，以该实例的 OpenAPI 核对路径、请求参数和响应模型。

## 选择接口族 {#api-families}

| 接口族 | 用途与稳定入口 |
| --- | --- |
| 原生 API | `/api/v1`，供注册中心集成查询技能、下载及调用受支持的发布操作 |
| CLI API | `/api/cli/v1`，原生 CLI 的身份、搜索和安装接口。参见 [CLI 认证 OpenAPI](https://github.com/iflytek/skillhub/blob/main/docs/api/authentication.openapi.yaml) |
| Web API | `/api/web`，供网页调用。写请求以浏览器会话及适用的 CSRF 校验执行 |
| ClawHub 兼容接口 | 兼容的搜索、解析和下载使用 `/api/v1/search`、`/api/v1/resolve`、`/api/v1/download`。参数和响应以 [ClawHub 集成契约](https://github.com/iflytek/skillhub/blob/main/docs/openclaw-integration.md) 为准 |

[路由权限与 Token 范围](https://github.com/iflytek/skillhub/blob/main/server/skillhub-auth/src/main/java/com/iflytek/skillhub/auth/policy/RouteSecurityPolicyRegistry.java)

## 身份与技能读取 {#skill-reads}

| 方法与路径 | 输入与结果 |
| --- | --- |
| `GET /api/v1/auth/methods` | 公开查询实例配置的登录方式 |
| `GET /api/cli/v1/auth/whoami` | 查询当前 CLI 身份，需要有效 Bearer 或 Web 会话 |
| `GET /api/cli/v1/skills/search` | 参数 `q` 和 `limit`。返回当前身份可见、可安装的搜索结果 |
| `GET /api/v1/skills/{namespace}/{slug}/resolve` | 用 `version` 指定精确版，或用 `tag` 指定标签。返回 `versionId`、解析后的版号、`fingerprint` 和 `downloadUrl` |
| `GET /api/v1/skills/{namespace}/{slug}/versions/{version}` | 返回所选版本的详情及其版本 ID。维护者可能读到授权的未发布预览 |
| `GET /api/v1/skills/{namespace}/{slug}/versions/{version}/download` | 按精确版和调用者权限下载。响应为 ZIP 或 302 对象存储重定向 |

CLI 认证契约下，Bearer 优先于会话。携带无效 Bearer 返回 401。省略 Bearer 时按当前会话或该路由允许的匿名权限处理。具体资源仍受可见范围和版本状态限制。[CLI 认证契约](https://github.com/iflytek/skillhub/blob/main/docs/api/authentication.openapi.yaml)

原生解析同时提供 `version` 和 `tag` 时拒绝。单独传 `hash` 时尝试匹配已发布版本，未匹配时可返回最新版本。调用者需要同一指纹时须检查 `matched` 与 `fingerprint`。按解析结果的精确版本下载，并对下载重定向按目标主机隔离认证头。[技能接口](https://github.com/iflytek/skillhub/blob/main/server/skillhub-app/src/main/java/com/iflytek/skillhub/controller/portal/SkillController.java) · [Runtime 操作指南](./runtime-integration.html)

## 发布与管理 {#management-apis}

| 操作 | 入口与授权 |
| --- | --- |
| 提交技能包 | `POST /api/v1/skills/{namespace}/publish`，上传 multipart 技能包，走目标空间的发布规则。[发布指南](./skill-publish.html) |
| 创建创作草稿 | `POST /api/v1/authoring/drafts`，使用浏览器会话和 CSRF 令牌。列出、编辑文件和运行校验的接口见[创作草稿](./skill-publish.html) |
| 领取套装安装计划 | `POST /api/v1/suites/{namespace}/{slug}/install-plan`，可选 `version` 和 `Idempotency-Key`。计划保存固定成员，并检查当前调用者的访问资格。[技能套装](./skill-suites.html) |
| 配置同步与审阅来源 | 依据平台或 TEAM 角色访问对应端点。[GitHub 同步管理契约](https://github.com/iflytek/skillhub/blob/main/docs/api/github-sync-admin.md) |
| Java 与 Go 同步协议 | `/internal/github-sync/v1` 使用独立服务身份。[Java–Go OpenAPI](https://github.com/iflytek/skillhub/blob/main/docs/api/github-sync-internal.openapi.yaml) |

## 响应与错误 {#api-responses}

原生 JSON 响应使用 `code`、`msg`、`data`、`timestamp`、`requestId`。业务成功时 `code` 为 `0`。部分错误另有 `errorCode` 和 `errorArgs`。下载和兼容接口按各自合同返回内容。

| 观察 | 调用方处理 |
| --- | --- |
| 401 | 核对凭据的实例、有效期与当前身份 |
| 403 或资源不可见 | 核对角色、动作 scope、命名空间和资源可见范围 |
| 400 | 读取稳定错误码和参数。精确版缺失或未发布也可能走此状态 |
| 429 | 降低请求频率，按响应及操作语义安排重试 |
| 服务端错误 | 保留时间、状态与 `requestId`。分享日志前移除令牌、Cookie 与签名 URL |

[通用响应模型](https://github.com/iflytek/skillhub/blob/main/server/skillhub-app/src/main/java/com/iflytek/skillhub/dto/ApiResponse.java) · [部署排查](./troubleshooting.html)
