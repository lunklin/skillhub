---
description: "比较单机 Compose、Kustomize 和 Helm，按选定方式核对上线结果。"
---

# 选择部署方式

已有注册中心的使用者可直接登录并[安装技能](../quickstart.html)。本页面向负责新实例、升级或恢复的部署方。

| 场景 | 路径 | 配置来源 |
| --- | --- | --- |
| 单机自托管 | [Docker Compose 部署](./deployment.html) | 发行清单 `compose.release.yml` 和该实例的 `.env.release`。一键安装由脚本准备运行目录 |
| 用仓库清单管理 Kubernetes | [Kustomize 部署](./kubernetes.html) | `deploy/k8s/` 的基础清单及所选 overlay，另配置 Secret |
| 用 Chart 管理 Kubernetes | [Helm 部署](https://github.com/iflytek/skillhub/blob/main/charts/skillhub/README.md) | `charts/skillhub/` 的 values 和 Secret。按目标 Chart 版本选择 values |
| 开发或容器回归 | [源码开发手册](https://github.com/iflytek/skillhub/blob/main/docs/dev-workflow.md) | 源码开发用 `make dev-all`，容器回归用 `make staging` |

Kustomize 和 Helm 各自创建应用资源。同一实例选择其中一条路径。升级既有实例前，登记当前路径、镜像版本、配置与持久存储位置，再使用同一路径更新。

## 核对部署结果

1. 准备 PostgreSQL、Redis 和技能包存储。按选定路径创建或连接依赖。升级前保留数据库和技能包的可恢复备份。
2. 核对访问地址、代理与登录方式。启动后先检查网页和 API 健康，再用实际访问地址验证登录。
3. 使用测试技能验证上传、扫描、审核和固定版安装。重启后复查资源和安装入口。采用 Kubernetes 时，清单渲染可验证资源配置，Pod 就绪和业务读写须在目标集群另验。
4. 按发布方式核对[安全扫描](./scanner.html)的要求。需要[头像机器审核](./avatar-moderation-configuration.html)或[前端动作统计](./frontend-analytics.html)时，按对应指南配置和验证。

配置来源见[发布 Compose](https://github.com/iflytek/skillhub/blob/main/compose.release.yml)、[Kustomize 手册](https://github.com/iflytek/skillhub/blob/main/deploy/k8s/README.md)和 [Helm Chart](https://github.com/iflytek/skillhub/blob/main/charts/skillhub/README.md)。
