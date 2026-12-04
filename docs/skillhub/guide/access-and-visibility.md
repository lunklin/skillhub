---
description: "核对平台角色、命名空间角色、所有权及资源的访问范围。"
---

# 权限与可见范围

登录身份、角色和资源状态共同决定某个操作是否可用。网页会话和 CLI 令牌分别授权到指定的注册中心。API Token 还受其动作范围限制。设置入口见[账号与访问令牌](./account-access.html)。

## 识别身份和权限范围

| 身份 | 判断范围 | 示例 |
| --- | --- | --- |
| 平台角色 | 整个实例的指定治理入口 | `SKILL_ADMIN` 与 `SUPER_ADMIN` 可创建团队命名空间 |
| 命名空间角色 | 具体命名空间中的成员资格和职责 | 活跃团队中的 `OWNER` 或 `ADMIN` 可维护成员。冻结和归档使用各自的治理规则 |
| 技能所有者 | 一条技能记录上的所有权 | 在“我的技能”读取和维护名下技能。所有者离开团队后，对原技能的所有者访问进入只读模式 |

审核权限还取决于申请类型、命名空间和审核人与提交人的关系。发起申请后，应从[审核指南](./review.html)确认可处理该申请的角色。空间级操作详见[命名空间治理](./namespace.html)。

## 按可见范围查找技能

| 可见范围 | 查找已发布版本的入口 |
| --- | --- |
| `PUBLIC` | 在市场查看公开且可分发的版本，可用匿名会话核对公开效果 |
| `NAMESPACE_ONLY` | 登录对应实例，以有该空间访问资格的身份查找 |
| `PRIVATE` | 由有权人员直接打开详情。所有者从“我的技能”定位，普通市场搜索不收录 |

详情可读时，还须检查所选版本的[发布和下载状态](./resource-states.html)。套装的安装计划也会检查每个固定成员的访问与可用性。遇到拒绝时，先核对登录实例、坐标、版号及成员资格，再按[搜索与安装指南](./skill-discovery.html)定位是搜索、读取还是安装受限。

源码依据见[命名空间角色](https://github.com/iflytek/skillhub/blob/main/server/skillhub-domain/src/main/java/com/iflytek/skillhub/domain/namespace/NamespaceRole.java)、[市场全文查询](https://github.com/iflytek/skillhub/blob/main/server/skillhub-search/src/main/java/com/iflytek/skillhub/search/postgres/PostgresFullTextQueryService.java)及[技能生命周期](https://github.com/iflytek/skillhub/blob/main/docs/14-skill-lifecycle.md)。
