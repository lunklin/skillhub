---
description: "按技能、版本、审核任务、Bundle 和头像候选区分状态及下一步。"
---

# 技能与审核状态

在技能详情、审核中心或 Bundle 进度页排障时，先确认状态属于哪个对象。

| 对象 | 常见判断 | 下一步 |
| --- | --- | --- |
| 技能 | `ACTIVE` 和 `ARCHIVED` 表示容器状态。隐藏是独立的治理设置 | 安装失败时同时检查技能状态和所选版本 |
| 技能版本 | `SCANNING` 等待扫描。 `SCAN_FAILED` 表示扫描执行失败。 `PENDING_REVIEW` 等待审核决定 | 查看 [扫描报告](./scanner.html) 或核对本次版本对应的审核申请 |
| 审核任务 | `PENDING` 期间版本可能仍为 `SCANNING`。 `APPROVED` 表示当前申请已获批准 | 在 [审核中心](./review.html) 确认申请事项，核对生效结果 |
| Bundle 导入操作 | `WAITING_FOR_MEMBERS` 等待成员。 `SUITE_DRAFT_CREATED` 表示已生成套装草稿 | 在 [Bundle 导入进度](./suite-bundle.html) 检查成员或继续发布套装 |
| 头像候选 | 候选、机器审核和人工审核分别记录状态 | 在 [头像与审核](./skill-avatars.html) 核对当前候选和生效头像 |

## 核对发布与安装

普通公开或团队内可见上传进入扫描和审核流程。私有上传完成适用流程后保留为 `UPLOADED`，可确认私有发布或按权限提审。下一版等待审核时，先前已发布版本仍可作为默认分发候选。

核对固定版本时查看版号及实际文件。`PUBLISHED` 表示已发布，下载还受资源可见范围、技能状态、版本撤下和对象就绪条件影响。`YANKED` 表示该版本已撤下，安装者需选用可用版本。完整操作见[从发布到安装](./release-and-install.html)。

依据见[技能版本枚举](https://github.com/iflytek/skillhub/blob/main/server/skillhub-domain/src/main/java/com/iflytek/skillhub/domain/skill/SkillVersionStatus.java)、[审核任务枚举](https://github.com/iflytek/skillhub/blob/main/server/skillhub-domain/src/main/java/com/iflytek/skillhub/domain/review/ReviewTaskStatus.java)及[技能生命周期](https://github.com/iflytek/skillhub/blob/main/docs/14-skill-lifecycle.md)。
