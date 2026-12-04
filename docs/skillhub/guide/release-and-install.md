---
description: "按作者、审核者和安装者的交接顺序验证同一个发布版本。"
---

# 从发布到安装

本流程覆盖作者提交、审核交接及安装者验证。操作前先确定注册中心、目标命名空间、所需[可见范围](./access-and-visibility.html)及用于验收的 Agent。

| 阶段 | 操作者 | 操作与交接结果 |
| --- | --- | --- |
| 提交 | 作者 | 按[发布指南](./skill-publish.html)准备 `SKILL.md` 和相关文件。提交后在“我的技能”记录坐标、目标版号和当前状态 |
| 扫描和审核 | 作者、审核人 | 公开或团队内可见版本按[扫描](./scanner.html)和[审核](./review.html)流程处理。私有版本从已上传状态确认发布。适用[团队内自动发布](./team-auto-publication.html)时，在审核记录核对系统决定 |
| 使用者读回 | 安装者 | 用实际使用者身份打开详情，选择目标版号。首次公开发布用匿名会话确认，新版更新时核对详情显示的是本次版号 |
| 安装与试用 | 安装者 | 按[搜索与安装指南](./skill-discovery.html)执行该版安装指令。核对目标目录中 `SKILL.md` 和版号，再在目标 Agent 中验证任务结果 |

## 选择套装路径

复用现有成员时，按[套装指南](./skill-suites.html)选择固定成员版本和入口技能。需要导入成员时，先按[Bundle 导入指南](./suite-bundle.html)预览变更并确认，等成员就绪及套装草稿生成后继续发布。安装者选择已发布的套装版本，核对计划中的成员版号及入口技能。

## 定位中断阶段

- 仍在扫描、待审或被拒绝时，在[状态对照](./resource-states.html)定位原申请，核对证据及处理角色。
- 详情可读但安装失败时，核对版号、成员权限、撤下状态及包就绪。套装还需核对计划中的受限成员。
- 文件已落地但 Agent 未识别时，核对安装目录、选择的 Agent 和工作区。用[快速开始](../quickstart.html)验证目标 Agent 的发现与执行步骤。

依据见[技能生命周期](https://github.com/iflytek/skillhub/blob/main/docs/14-skill-lifecycle.md)和[业务流程](https://github.com/iflytek/skillhub/blob/main/docs/05-business-flows.md)。
