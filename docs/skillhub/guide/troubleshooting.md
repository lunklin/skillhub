---
description: "排查健康检查、API 502、登录会话、配置与端口、数据库卷和开发启动。"
---

# 排查部署与服务故障

本页适用于部署方和源码开发者。先记录实际实例地址、部署路径和版本。Docker 命令从该实例包含 `compose.release.yml` 的运行目录执行，并保留原项目名、环境文件和覆盖清单。Kubernetes 实例用该实例的 namespace 和资源名，参见 [Kustomize 运维指南](./kubernetes.html)。

## 确认健康与运行版本 {#health-and-version}

从发布 Compose 的运行目录检查服务及当前 Java 容器的健康接口。

```bash
docker compose --env-file .env.release -f compose.release.yml ps
docker compose --env-file .env.release -f compose.release.yml exec -T server \
  wget -qO- http://127.0.0.1:8080/actuator/health
```

健康接口应返回 `"status":"UP"`。服务无法启动时，先查看启动错误。健康通过后仍需从实际入口验证登录和代表性业务操作。默认健康和信息端点为 `/actuator/health` 与 `/actuator/info`。指标暴露与 Prometheus 导出按部署配置核对。[可观测性指南](https://github.com/iflytek/skillhub/blob/main/docs/observability-developer-guide.md)

从运行容器查实际镜像。日志定位使用响应中的 `requestId`，共享前移除凭据和签名 URL。

```bash
server_id=$(docker compose --env-file .env.release -f compose.release.yml ps -q server)
docker inspect --format '{{.Config.Image}} {{.Image}}' "$server_id"
skillhub version
```

`server_id` 为空时先定位正确项目和容器状态。需要定制时，从该版本源码和对应构建文件开始。[源码开发手册](https://github.com/iflytek/skillhub/blob/main/docs/dev-workflow.md)

## 网页可访问，但 API 返回 502 {#api-502}

1. 用上面的命令检查 Server。网页静态资源可以在 Server 故障期间继续提供。
2. 从同一运行目录读取近期启动日志。首次失败时检查 Flyway、数据库连接、Redis 和必需的匿名下载 Cookie 签名密钥。
3. Server 健康时，核对 Web 的 `SKILLHUB_API_UPSTREAM` 与容器网络。发布 Compose 默认指向 `http://server:8080`。从实际公开地址重试 `/api/v1/auth/methods`。成功时返回当前实例的登录方式。

```bash
docker compose --env-file .env.release -f compose.release.yml logs --tail=100 server
```

签名密钥缺失或仍为占位值时，在该实例的私有配置填写至少 32 字符的随机值，再重建 Server。已有稳定密钥的实例保留原值。

## 登录后返回登录页 {#login-session}

1. 在浏览器网络面板依次检查登录响应和随后的身份请求。登录失败时记录业务错误。登录成功而身份请求返回 401 时检查会话 Cookie 是否保存并随请求发送。
2. 核对最终 URL 的 Host、协议、端口和子路径，及 `SKILLHUB_PUBLIC_BASE_URL`。HTTPS 由入口代理终止时，按部署拓扑核对转发头和 `SESSION_COOKIE_SECURE`。代理必须覆盖客户端传来的转发头后才启用受信转发协议。
3. Cookie 已发送仍失败时检查 Server 的 Redis 会话连接。保持原数据库和存储卷。修正配置后，从用户实际访问地址登录并刷新页面验证会话。

[部署与上线验收](./deployment.html)

## 配置不生效或端口占用 {#config-and-ports}

核对实际使用的 `--env-file` 和配置来源。`.env.release.example` 用于初次创建实例。既有实例在原配置中修改所需键，保留其他值。Compose 的 `restart` 不会重新注入环境变量。以原项目参数更新受影响的服务。

```bash
docker compose --env-file .env.release -f compose.release.yml up -d server
```

端口冲突时先确认占用者。在 macOS 或安装了 `lsof` 的 Linux 可使用以下只读检查。

```bash
lsof -nP -iTCP:80 -sTCP:LISTEN
lsof -nP -iTCP:8080 -sTCP:LISTEN
```

发布 Compose 的宿主机 Web 和 API 端口默认是 80 和 8080。按冲突端口调整 `WEB_PORT` 或 `API_PORT`，只在实际用户入口改变时更新公网地址和代理配置。更新后检查 `ps` 的端口映射并访问站点。

## PostgreSQL 卷无法写入 {#postgres-volume}

报告无法写入 `postmaster.pid` 或 `pg_wal` 时检查运行容器的实际挂载。发布 Compose 默认使用 `postgres_data` 命名卷。自定义 bind mount 时，先取得目标镜像内的 postgres UID/GID 和主机目录权限，再核对 SELinux、AppArmor 或挂载服务的限制。

权限修复和切换卷前先备份，识别原数据目录和恢复位置。使用副本验证数据库能写入、Flyway 校验通过且原数据可读。[数据库与存储](./deployment.html#database-and-storage)

## 本地开发启动失败 {#local-development}

从源码仓库根目录执行检查。本地后端日志可用 `make dev-logs SERVICE=backend` 查看。启动失败时从第一条错误区分依赖下载、JDK 与端口问题。[源码开发手册](https://github.com/iflytek/skillhub/blob/main/docs/dev-workflow.md)

### Maven 依赖下载 {#maven-download}

出现 `Could not transfer artifact` 时核对失败的仓库和网络。需要项目提供的 Maven 配置时，先查看 `server/.mvn/settings.xml`，在单次构建使用 `-s` 选项以保留用户现有配置。下载完成后重新运行原开发命令并查看后端日志。

### 核对 Java 版本 {#java-version}

运行 `java -version`，并核对 Maven 显示的 Java 路径。后端开发使用 Java 21。出现 class file 版本错误时先让当前开发终端使用正确的 JDK，再重新构建。端口冲突时先确认监听进程和用途。[端口排查](#config-and-ports)
