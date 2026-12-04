---
description: "区分技能、发布版本、套装成员快照和 Bundle 导入声明。"
---

# 注册中心的资源与版本

注册中心保存技能包、版本、套装及其分发规则。Agent 从安装目录读取技能，并在自己的运行环境中执行。注册中心的发布、扫描和安装记录各有用途，执行结果须在目标 Agent 中核验。

| 资源 | 保存的内容 | 适用任务 |
| --- | --- | --- |
| 技能 | 命名空间内的坐标，如 `@research/summarize`，以及该技能的版本历史 | 独立查找、维护或安装一个技能 |
| 技能版本 | 版号、技能包和该版的展示快照 | 复现既有安装或检查某次发布的文件 |
| 技能套装版本 | 固定的成员版本及入口技能 | 一起安装一组经过版本配对的技能 |
| 套装 Bundle | 导入时使用的成员声明，可随附技能包 | 预览成员差异，导入成员并准备套装草稿 |

替换技能的当前发布版不会改变既有套装所固定的成员。成员被撤下或无法访问时，套装仍保留历史快照，新的安装计划可能不可用。

命名空间决定资源归属。查找坐标时还须核对登录的注册中心；两个实例可以各有一个 `@research/summarize`。需要复现内容时，记录注册中心地址、坐标及版号，或记录套装及其版号。

## 相关操作

- [搜索与安装技能](./skill-discovery.html)
- [管理技能套装](./skill-suites.html)
- [通过 Bundle 导入套装](./suite-bundle.html)
- [权限与可见范围](./access-and-visibility.html)
- [技能与审核状态](./resource-states.html)

源码依据见[技能生命周期](https://github.com/iflytek/skillhub/blob/main/docs/14-skill-lifecycle.md)、[套装安装查询](https://github.com/iflytek/skillhub/blob/main/server/skillhub-domain/src/main/java/com/iflytek/skillhub/domain/suite/SkillSuiteQueryService.java)及[Bundle 操作状态枚举](https://github.com/iflytek/skillhub/blob/main/server/skillhub-domain/src/main/java/com/iflytek/skillhub/domain/suite/bundle/SkillSuiteBundleOperationStatus.java)。
