---
description: "查阅技能、账号、发布、安全扫描和部署的常见问题及对应操作指南。"
outline: 2
---

# 常见问题

按问题查找结论及完整操作指南。服务接口见[接口参考](./guide/api-reference.html)。

## 产品与技能

### Q: SkillHub 和 ClawHub 有什么区别？

SkillHub 提供自托管技能注册中心，涵盖权限、发布审核和扫描。[兼容接口范围](./guide/api-reference.html#api-families)

### Q: 如何使用 CLI 工具管理技能包？

先核对注册中心、CLI 登录身份和安装目标。按需搜索、安装固定版或提交包。[快速开始](./quickstart.html) · [CLI 参考](./guide/cli.html)

### Q: 支持多租户吗？

命名空间提供逻辑隔离。要求独立运行基础设施时分别部署实例。[权限与可见范围](./guide/access-and-visibility.html)

### Q: 如何搜索或操作指定命名空间中的技能包（Skill）？

市场查看命名空间筛选，CLI 使用完整的命名空间坐标。搜索范围取决于当前账号的访问资格。[搜索与安装](./guide/skill-discovery.html)

### Q: skill 可以起中文名吗？

展示名可使用中文。用于安装的 slug 仍按坐标校验规则处理。[展示名称与标识](./guide/skill-publish.html)

### Q: 未审核的 skill 可以下载吗？

公开分发以可安装的已发布版本为准。作者或审核人的预览还需满足当前版本和资源的访问规则。[状态与下载资格](./guide/resource-states.html)

### Q: 使用 CLI（发布 / 下载等）对服务端版本有要求吗？

按实际命令核对客户端版本与目标实例能力。Suite 安装要求服务端声明 `skill-suite-v1`。[CLI 参考](./guide/cli.html)

### Q: SkillHub 可以用来分发 Plugin 吗？

注册中心使用技能包和套装分发。Plugin 的安装契约独立于这两类资源。[资源与版本](./guide/registry-concepts.html)

### Q: 如何批量安装多个技能包？

固定一组成员版本可安装 Suite。团队工作区用 CLI 同步。独立技能可分别安装。[Suite 安装](./guide/skill-suites.html) · [CLI 同步](./guide/cli.html)

### Q: 技能套装保存草稿后，在哪里提交审核？按钮不显示或不可用怎么办？

在有管理权限的套装版本中查看发布检查清单。逐项核对状态、入口技能和固定成员。[套装提交检查](./guide/skill-suites.html#suite-submission-checks)

### Q: 安装技能套装后，概述会变成一个可调用的技能吗？

安装交付固定成员的技能目录。按照套装指定的入口技能在目标 Agent 中验证使用。[安装后使用](./guide/skill-suites.html)

## 账号与权限

### Q: 支持哪些认证方式？

支持本地账号及部署方配置的 OAuth 登录。实例开放的方式以登录页与登录方式接口为准。[登录方式](./guide/account-access.html)

### Q: 为什么管理员（admin）和普通用户都无法创建命名空间？

先确认实际账号拥有 `SKILL_ADMIN` 或 `SUPER_ADMIN` 平台角色。满足角色要求后再检查名称校验和响应错误。[创建团队命名空间](./guide/namespace.html)

### Q: 部署后输入正确的账号密码，却又跳回登录页？

先看登录响应和下一次身份请求。登录成功后身份请求仍失败时，检查 Cookie、代理和会话存储。[会话排查](./guide/troubleshooting.html#login-session)

### Q: 如何修改 admin 密码？修改配置后不生效？

初始化密码仅供创建本地凭证。已有账号应通过修改或找回密码流程处理。[账号与访问令牌](./guide/account-access.html#bootstrap-and-sso)

### Q: 修改 / 找回密码必须使用邮箱验证码吗？

找回密码使用邮件验证码。已登录且知道旧密码时可直接修改。[修改与找回密码](./guide/account-access.html)

### Q: 如何隐藏或删除登录页的第三方 SSO 登录方式？

在实际部署配置取消不使用的 OAuth 供应商，并使用登录方式接口读回。[OAuth 配置](./guide/account-access.html#bootstrap-and-sso)

### Q: 通过 OAuth（GitHub / GitLab 等）登录的账号，如何取得管理员权限？

符合实例规则的首次外部登录可按已验证邮箱取得指定角色。已有账号走平台授权。[外部账号授权](./guide/account-access.html#external-role-grants)

## 发布与安全扫描

### Q: 技能包大小有限制吗？

应用默认包上限为 100 MiB。代理请求体、multipart 请求以及扫描器可各有上限。[包与标识限制](./guide/skill-publish.html#package-limits)

### Q: 关闭扫描后，还能上传和发布技能吗？

普通公开和团队内可见上传要求扫描开启。私有上传及已有版本的范围调整各有条件。[扫描开关与发布](./guide/scanner.html)

### Q: SkillHub 的安全扫描（Skill Scanner）是讯飞自研的吗？使用什么协议？

SkillHub 编排扫描并保存报告。扫描镜像使用 Cisco 的 scanner 包，通过 HTTP 接入。[扫描协议与版本](./guide/scanner.html#scanner-runtime)

### Q: SkillHub 使用的 cisco-ai-skill-scanner 是哪个版本？

按目标发行的镜像构建清单核对依赖版本。[扫描协议与版本](./guide/scanner.html#scanner-runtime)

### Q: Scanner 应该使用 upload mode 还是 local mode？

仓库部署默认使用上传模式。目录模式要求两个服务在同一路径访问同一挂载。[扫描部署模式](./guide/scanner.html#scanner-runtime)

### Q: 安全审计显示“未发现高风险问题”，是否代表没有任何 findings？

无高风险结论时仍可存在低等级发现项。审核时读取该版本的实际明细。[报告判读](./guide/scanner.html)

### Q: 如何滚动升级到 Scanner 2.1.0？

先升级兼容的 Server，排空旧 Server 的扫描，再切换 Scanner。升级后复验健康和一次实际扫描。[扫描器升级](./guide/scanner.html#scanner-runtime)

### Q: 使用 CLI `skillhub publish` 报错 `registry returned 400` 怎么排查？

保留响应错误与请求 ID。按报告分类核对包、名称、目标命名空间及版本，修正后再提交。[发布排查](./guide/skill-publish.html#publish-errors)

### Q: 技能包的目录结构有什么要求？

ZIP 根目录须包含带 `name` 与 `description` 的 `SKILL.md`。[包结构](./guide/skill-publish.html)

### Q: 技能包里可以放 API Key、Token 等凭据吗？

发布前移除真实凭据。技能说明可列出所需环境变量名，由运行环境提供值。[包与标识限制](./guide/skill-publish.html#package-limits)

### Q: 发布时报“技能包校验失败 / malformed input”怎么办？

先判断报错来自 ZIP 文件名解码、文本内容还是元数据校验。重打包时使用 UTF-8 文件名编码。[发布排查](./guide/skill-publish.html#publish-errors)

### Q: 技能包能包含多少个文件？提示文件数超限怎么办？

默认包文件上限为 100 个。先删除无关文件，再按目标部署的配置核对可设上限。[包限制](./guide/skill-publish.html#package-limits)

## 部署与运维

### Q: 如何备份数据？

在同一备份窗口保存数据库、实际包存储和部署配置。恢复时先在隔离实例验证登录和固定版安装。[备份与升级](./guide/deployment.html)

### Q: 如何配置 HTTPS？

在外部代理配置 TLS，转发至实际 Web 端口。设置公网地址后从最终域名验证登录和会话 Cookie。[TLS 与访问地址](./guide/troubleshooting.html#login-session)

### Q: 如何监控 SkillHub？

用健康接口和请求 ID 区分服务故障与单次请求错误。指标接入按部署方式单独配置。[运行检查](./guide/troubleshooting.html#health-and-version)

### Q: 如何升级 SkillHub？

备份后按原部署路径升级，检查迁移、登录和实际包读写。回退前核对数据库迁移兼容性。[升级流程](./guide/deployment.html)

### Q: 推荐的部署方式是什么？可以自己拉镜像手动部署吗？

按实例类型选择 release Compose、Kustomize 或 Helm。各路径说明其配套依赖、配置文件和验证步骤。[部署选型](./guide/deployment-options.html)

### Q: 用 Kubernetes 部署对集群版本有要求吗？

仓库 Kubernetes 指南列出的前置版本为 1.24+。另外核对 StorageClass、镜像和 Ingress 条件。[Kubernetes 前置条件](./guide/kubernetes.html)

### Q: SkillHub 支持哪些 PostgreSQL 版本？

将部署默认版本、当前测试覆盖和跨大版本迁移分开核对。[PostgreSQL 选型](./guide/deployment.html#database-and-storage)

### Q: SkillHub 支持 MySQL 数据库吗？

应用的数据库配置与迁移以 PostgreSQL 为目标。[数据库与存储](./guide/deployment.html#database-and-storage)

### Q: 如何查看 SkillHub 的版本？想做定制（如修改 logo）怎么办？

查看运行容器实际使用的镜像及版本标签。CLI 用 `skillhub version`。定制可从实际运行版本的源码开始。[检查运行版本](./guide/troubleshooting.html#health-and-version)

### Q: 页面能打开，但登录 / 注册接口返回 502？

确认 Web 转发的 Server 是否就绪。查看 Server 启动错误、上游地址及容器网络。[API 502 排查](./guide/troubleshooting.html#api-502)

### Q: 改了配置为什么不生效？

核对原实例的运行目录和环境文件。注入容器的环境变量在重建受影响服务后才更新。[配置与端口](./guide/troubleshooting.html#config-and-ports)

### Q: 启动时报 `bind: address already in use`（80 端口被占用）怎么办？

确认占用的是哪个宿主机端口，再选择可用端口并核对对外地址。[配置与端口](./guide/troubleshooting.html#config-and-ports)

### Q: SkillHub 运行时需要哪些外部依赖？

运行需要 PostgreSQL、Redis，以及本地或 S3 兼容包存储。扫描等可选组件按发布路径配置。[数据库与存储](./guide/deployment.html#database-and-storage)

### Q: PostgreSQL 容器写入 `postmaster.pid` 或 `pg_wal` 时报告 `operation not permitted` 怎么办？

核对 PGDATA 的实际挂载、镜像用户以及文件系统写入能力。变更前备份并验证恢复位置。[数据库卷排查](./guide/troubleshooting.html#postgres-volume)

## 开发与反馈

### Q: 遇到问题怎么办？

按症状定位层次，保存实际版本与请求 ID。反馈时提供脱敏错误和最小复现。[故障排查](./guide/troubleshooting.html) · [GitHub Issues](https://github.com/iflytek/skillhub/issues)

### Q: 本地开发启动失败怎么办？

从仓库根目录检查 JDK、依赖下载、端口和后端日志。[本地开发启动排查](./guide/troubleshooting.html#local-development)

#### 1. Maven 依赖下载失败（网络超时）

[查看排查步骤](./guide/troubleshooting.html#maven-download)

#### 2. Java 版本不匹配

[查看排查步骤](./guide/troubleshooting.html#java-version)

#### 3. 端口被占用

[查看排查步骤](./guide/troubleshooting.html#config-and-ports)

#### 4. 查看详细日志

[查看排查步骤](./guide/troubleshooting.html#local-development)
