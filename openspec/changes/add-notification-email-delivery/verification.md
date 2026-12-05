# #978 验证设计与追踪矩阵

**2026-12-04 fork 状态为补验完成一轮，交付门禁仍有未完成项。** 第 8 节记录本轮执行和待补范围。2026-10-22 首轮独立复核曾因历史清理无界、租约边界和实际重启证据不足撤回整体验收结论。后续修复与重跑按提交保留在 #1004 及本文件第 8 节。

## 1. 源码基线与事实入口

基线 `4811b96129802be5028d5e4bc1b7b6a158b5b7bb`；设计范围为 `proposal.md` 所列模块。

| 源码路径 | 基线事实 | 覆盖需求 |
|---|---|---|
| `server/skillhub-app/src/main/java/com/iflytek/skillhub/listener/NotificationEventListener.java` | 提交后异步监听；订阅同属 PUBLISH；多种审核/提升/举报事件 | REQ-001/REQ-003/REQ-005/REQ-006 |
| `server/skillhub-notification/src/main/java/com/iflytek/skillhub/notification/service/NotificationService.java` | IN_APP 关闭提前返回 | REQ-001/REQ-005 |
| `server/skillhub-notification/src/main/java/com/iflytek/skillhub/notification/service/NotificationPreferenceService.java` | 默认 true，只支持站内布尔值 | REQ-001/REQ-004 |
| `server/skillhub-notification/src/main/java/com/iflytek/skillhub/notification/domain/NotificationCategory.java` | 四个现有类别 | REQ-001/REQ-003 |
| `server/skillhub-notification/src/main/java/com/iflytek/skillhub/notification/service/NotificationCleanupTask.java` | 站内已读/未读独立清理 | REQ-009 |
| `server/skillhub-domain/src/main/java/com/iflytek/skillhub/domain/user/UserAccount.java` | 无独立邮件证明和地址修订号 | REQ-010/REQ-012/REQ-013 |
| `server/skillhub-auth/src/main/java/com/iflytek/skillhub/auth/identity/IdentityBindingService.java` | 外部可信 claim 可写 email，未存通用持久证明 | REQ-010/REQ-012 |
| `server/skillhub-auth/src/main/java/com/iflytek/skillhub/auth/merge/AccountMergeService.java` | 合并可替换主账号邮箱 | REQ-012 |
| `server/skillhub-app/src/main/java/com/iflytek/skillhub/bootstrap/BootstrapAdminInitializer.java` | 初始化可改邮箱 | REQ-012 |
| `server/skillhub-app/src/main/java/com/iflytek/skillhub/bootstrap/LocalDevDataInitializer.java` | 本地初始化同样是邮箱写入点 | REQ-012 |
| `server/skillhub-auth/src/main/java/com/iflytek/skillhub/auth/local/PasswordResetService.java` | 已有 SMTP，但验证码用途是重置密码 | REQ-003/REQ-010/REQ-011 |
| `server/skillhub-app/src/main/java/com/iflytek/skillhub/controller/portal/NotificationPreferenceController.java` | 两个既有站内偏好 API 别名 | REQ-001/REQ-009 |
| `server/skillhub-app/src/main/java/com/iflytek/skillhub/task/ScanTaskOutboxDispatcher.java` | 既有租约/调度参考，不等于邮件实现 | REQ-006/REQ-007 |
| `server/skillhub-infra/src/main/java/com/iflytek/skillhub/infra/jpa/ScanTaskOutboxJpaRepository.java` | 可参考真实数据库领取模式 | REQ-006 |
| `server/skillhub-auth/src/main/java/com/iflytek/skillhub/auth/settings/SystemSetting.java` | 系统普通配置可复用的持久模型 | REQ-009 |

## 2. 正常流程与变更流程

下表定义验收判据；逐项执行状态由固定提交的验收记录维护。同方法的数据变体可合并执行，但不能把正常回归借作新功能证据，也不能以“过期之后”一次断言代替“之前／恰好到期／之后”三个边界。受控状态或旧写入方式替身不等同于真实进程崩溃、重启或旧应用镜像回退。

| 用例 | 轨道/场景 | 需求 | 数据和动作 | 独立判据/最终状态 | 验证层 |
|---|---|---|---|---|---|
| TC-001 | 正常：发布→审核→站内查看；SCN-002 | REQ-001/REQ-005 | 邮件总开关关，复测四类站内消息及已读/删除 | 原接收者、分类、权限、站内偏好完全不变；无 SMTP | 集成+浏览器 |
| TC-002 | 正常：密码重置；SCN-007 | REQ-003/REQ-011 | 所有业务邮件 OFF/DIGEST，走原重置流程 | 原安全码流程保持可用，不能交叉消费通知验证 | 集成+捕获器 |
| TC-003 | 模式矩阵；SCN-001/SCN-002/SCN-006 | REQ-001/REQ-003 | 四类×三模式，IN_APP on/off，空偏好 | 邮件默认 OFF、渠道独立；即时不等窗口，旧 API 不变 | 参数化服务+API |
| TC-004 | 摘要主路径；SCN-003 | REQ-002 | 同用户 12 更新+3审核，另有另一用户 | 一人一个窗口一批次，15项两节，另一用户独立 | PostgreSQL+SMTP |
| TC-005 | 摘要上下界；SCN-004 | REQ-002 | 0/1/49/50/51/大量项、UTC窗口边界；站内OFF+51项及站内记录删除 | 空不发；超过50仍一批次且原始记录总数准确，非全局精确可见总数；独立邮件详情分页可见合法其余项，过期明确提示且不串用户；窗口边界无重叠 | 可控时钟+集成+浏览器 |
| TC-006 | 封口竞争；SCN-005 | REQ-002/REQ-006 | 两线程入箱与封口、长事务迟到 | 固定成员不变，迟到项可接纳、不丢、不重开旧批次 | PostgreSQL并发屏障 |
| TC-007 | 变更/关闭；SCN-008/SCN-009/SCN-027 | REQ-004/REQ-013 | OFF、总开关关闭、模式互换、周期变更、再开启 | 未发项正确抑制、不历史重放；旧窗口按明确快照规则完成 | 状态机+集成 |
| TC-008 | 事务隔离；SCN-010/SCN-011 | REQ-005 | 业务回滚、站内成功邮件入箱失败、SMTP故障 | 回滚无任务；已提交业务/站内不被邮件失败撤销；记录入口局限 | 集成+故障注入 |
| TC-009 | 实例去重；SCN-012 | REQ-006 | 同事件重放、同技能不同版本、合法重复生命周期；接纳窗口前/边界/后和清理后重放 | 窗口内同事件仅一项，不同合法实例均存在；过期重放拒绝，occurredAt不被重设；不承诺永久账本 | 参数化+PostgreSQL |
| TC-010 | 两 worker 竞争；SCN-013 | REQ-006 | 相同due批次、CLAIMED/SENDING租约过期、旧token、网络阻塞 | 单owner，旧worker不能确认；未授权可回收，已授权过期UNKNOWN；SMTP等待不占DB长事务 | 多实例集成 |
| TC-011 | 重试边界；SCN-014 | REQ-007 | 真实 Spring SMTP 连接拒绝/DNS 失败、RCPT 451→恢复、永久 550、24小时恢复截止时间 | 明确连接前失败与 4xx 进入24小时退避；永久拒绝终结，DATA后结果不确定仍为 UNKNOWN；恢复不新建重复逻辑批次 | JavaMailSenderImpl+可控时钟+SMTP协议夹具 |
| TC-012 | 不确定发送；SCN-015 | REQ-007 | DATA后断连、确认前崩溃、租约到期、人工重试 | UNKNOWN不盲目重发；管理员重试审计且说明重复风险 | SMTP故障+进程故障注入 |
| TC-013 | 资格变化；SCN-016/SCN-026 | REQ-008/REQ-013 | 退订、退出空间、撤角色、隐藏/删除资源、账号停用 | 不合格项抑制，其他项可投递，旧权限不能泄露内容 | 业务集成 |
| TC-014 | 模板与隔离；SCN-017 | REQ-008 | 同邮箱不同账号、HTML/换行、恶意Host/URL、子路径 | 不混信、不含敏感正文、链接白名单且重新鉴权 | 模板+API+浏览器 |
| TC-015 | 系统设置权限；SCN-018 | REQ-009 | 普通/空间管理员/超级管理员、缺SMTP、配置冲突 | 仅超管可写/重试；默认关闭；版本冲突不覆盖新值 | API权限+集成 |
| TC-016 | 清理与升级；SCN-019 | REQ-009 | 站内删除、已读/未读清理、邮件保留期边界与清理后同事件重放；新应用验邮→回退旧应用改址→再升级 | 正常清理不删未完成队列；保留期不得短于接纳窗口，旧事件清理后不能重入箱；回退维护明确抑制队列/失效证明，旧应用改址后不得恢复旧验邮资格，业务数据及站内兼容 | 迁移+集成 |
| TC-017 | 正常验邮；SCN-020 | REQ-010 | 有/无当前邮箱，正确挑战，已验证后开启类别 | 只对当前账号当前地址产生证明，无邮箱不发备用地址 | API+SMTP+浏览器 |
| TC-018 | 主体与用途；SCN-021 | REQ-010/REQ-011 | 匿名、另一用户、伪造userId/收件地址、重置码混用 | 全部拒绝，目标账号/邮箱/角色/会话不变 | 安全负向API |
| TC-019 | 挑战边界；SCN-022 | REQ-011 | 到期前/点上/后、错误4/5/6次、冷却59/60秒、限流 | 明确上限，旧码失效，明文码不落库/日志 | 可控时钟+安全检查 |
| TC-020 | 挑战并发；SCN-023 | REQ-011 | 双确认、重发与确认、SMTP失败 | 仅最新挑战可消费一次，发送失败不等于已验证 | PostgreSQL并发+SMTP |
| TC-021 | 地址修订；SCN-024/SCN-025 | REQ-012 | A→B→A、同地址重存、外部同步/初始化/账号合并 | 所有写入遵循修订号，旧证明失效；不迁移次账号队列/偏好 | 单元+跨模块集成 |
| TC-022 | 队列中换址；SCN-026/SCN-027 | REQ-013 | 入箱后换邮箱、停用/合并/OFF与发送授权双向并发屏障、重新验邮 | 变更先提交则拒绝授权且零SMTP；授权先提交则仅该在途尝试可能发送、后续尝试重查；不改投未验新址，不补历史事件 | 状态机+并发集成 |

## 3. 八类覆盖决定

| 类别 | 计划覆盖 | 说明 |
|---|---|---|
| 主路径 | TC-001/002/003/004/017 | 正常回归与邮件新流程分别举证 |
| 边界 | TC-005/007/019 | 窗口、数量、有效期、错误次数、冷却 |
| 负向 | TC-008/018/019 | 回滚、错误码、非法主体与用途 |
| 特殊/兼容 | TC-003/014/016/021 | 老用户默认值、旧客户端、别名、地址写入与部署子路径 |
| 失败/恢复 | TC-008/011/012/020 | 确定失败恢复与UNKNOWN分别验证，不混称恰好一次 |
| 权限/安全 | TC-013/014/015/018 | 当前资格、越权、最小内容及收件人隔离 |
| 状态迁移 | TC-007/010/012/016/021/022 | 持久队列、开关、邮箱修订及清理终态 |
| 并发/异步 | TC-006/009/010/012/020/021 | 封口、去重、领取、崩溃、挑战与邮箱写入竞争 |

## 4. 六维输入与组合选择

| 维度 | 代表值 | 对应测试 |
|---|---|---|
| 角色/权限 | 匿名、普通用户、技能作者、订阅者、空间管理员、超级管理员、停用/合并账号 | 003/013/015/018/022 |
| 初始状态 | 全新/旧账号、未验/已验/失效、空队列、收集中/已封口/租约中/重试/UNKNOWN/终态 | 005/006/007/010/012/017/021 |
| 输入数据 | 四类别×三模式；0/1/50/51/大量项；单/多技能；同/不同用户；空/恶意文本；地址往返 | 003/004/005/009/014/019/021 |
| 依赖故障 | SMTP连接拒绝/临时/永久/接受未知，数据库入箱失败，进程崩溃 | 008/010/011/012/020 |
| 时间/并发 | UTC窗口边界、延迟入箱、租约到期、确认/重发竞争、邮箱/权限变更与发送竞争 | 005/006/010/012/019/020/021/022 |
| 配置/兼容 | 总开关、SMTP缺失、部署初始化与DB优先级、旧站内API、子路径、中英文、双实例 | 001/003/007/014/015/016 |

不展开全部笛卡尔积：四类×三模式做完整参数化；影响资格的“总开关/邮箱有效/类别非OFF/账号与资源资格”用决策表逐项翻转证明拒绝；多实例和SMTP不确定性单独测试，不能用mock happy path代替。

## 5. 完成门禁和限制

- 设计批准后才实施；每个 REQ 必须有当前 SHA 的 passed 用例，不能靠本文“计划覆盖”通过发布门禁。
- 真实 PostgreSQL 验证唯一键、事务、并发领取与封口；可控时钟验证窗口/重试；本地 SMTP 捕获器验证封数、收件人、内容及失败协议。
- UI/设置/验邮需在精确 SHA 的标准 Compose 预览上用浏览器交互验证，检查页面、网络、最终数据库状态及无未解释错误。
- 实现时按项目 Makefile 运行相关后端/前端/类型生成检查，扩大范围用于共享邮箱修订与事件结构变化；源码测试、镜像启动、SMTP接受、真实收件箱送达分别报告。
- 业务提交至异步入箱前的崩溃窗口仍未闭合，应以故障分析和实际边界记录，而非把它列成“已保证不丢失”。
- 企业邮箱送达和生产部署另验。第 8 节记录 fork 候选的实际运行、负载范围与待补验项目。

## 6. 最初方案历史检查（2026-10-22，非当前新增范围覆盖证明）

| 检查 | 实际结果 | 证据边界 |
|---|---|---|
| `openspec validate add-notification-email-delivery --strict` | 通过 | 证明规格结构有效，不证明实现正确或产品方案已批准 |
| 追踪与源码引用检查 | 13个唯一REQ、27个唯一SCN全部显式映射到22组计划用例；15个完整源码路径均存在 | 是方案完整性检查，22组业务用例仍全部未执行 |
| 新文档空白检查、实施状态检查 | 6份Markdown无空白错误，实施任务全部保持未勾选 | 对未跟踪新文件使用 `git diff --no-index --check` 检查；其正常差异退出码与空白诊断分开判断 |
| 独立技术方案审查 | `trellis-check /root/review997` 完成一次全文审查及一次仅针对修订的复核；3项major均闭合，无剩余major | 不代替实施后的代码Review、测试、SMTP及运行验收 |

本轮审查及修订：

1. 明确 CLAIMED 与 SENDING 授权线性点、统一锁序、换址/关闭在边界两侧的结果，以及 SENDING 租约过期只能保守进入 UNKNOWN；同步 REQ-004/006/008/013 和 TC-010/022。
2. 摘要溢出改用邮件独立的分页详情，不依赖站内消息开启或保留；同步 REQ-002、候选API、页面任务和 TC-005。
3. 去重改为不可变发生时间与有限历史接纳窗口，保留期限覆盖窗口，清理后的旧事件不能重新入箱；同步 REQ-006、TC-009/016 和任务。
4. 自查补齐旧应用回退不维护邮箱修订号的边界：回退前停worker、使通知证明/挑战失效并抑制队列，再升级不恢复旧证明。

用户随后批准实施；基础代码已提交并推送至 Draft PR #1004，积压补充在实施中。发布、合并和真实外部发信仍未授权；不得把本段历史检查冒称为新增需求验收。


## 7. 积压恢复补充验收判据

| 用例 | 需求 | 必测交错/输入 | 判据 |
|---|---|---|---|
| TC-023 | REQ-014 | 同用户 4/1000 个到期窗口、多实例同时 CLAIMED、恢复中继续来新事件、两个用户同邮箱、不同 emailRevision | 固定范围只一封恢复汇总；原事件时间和来源不变；用户/修订隔离；旧 CLAIMED 不能独立发；即时不混入 |
| TC-024 | REQ-014/REQ-004/REQ-013；SCN-033 | 源封一半后崩溃；PREPARING 租约到期；SENDING 阻塞时平台/类别 OFF→ON 或账号停用→恢复，随后 SMTP 返回明确 TEMP；UNKNOWN/FAILED 后关闭重开并人工 retry；人工 retry 遇另一 root；保留清理 | 从持久游标续同一 root；在途一次仍按结果记账，但取消前旧项不获得第二次自动或人工授权；新合法项可发；UNKNOWN 不自动重发；活跃恢复组与去重事实保留；人工竞争明确冲突 |
| TC-025 | REQ-015/REQ-008 | 海量项/全部失权/首有效项在后页、资源在分页与授权之间变化、详情翻页 | 每次最多有限行/有限事务；不全量装内存；无有效项不发空信；最终预览复核；展示原始数而非精确可见数，详情按当前权限过滤 |
| TC-026 | REQ-015/REQ-007 | SMTP 和清理同时阻塞、重复触发千次、其他用户即时与摘要、实例关闭、供应商临时拒绝与 DATA 不确定；巨型恢复组大量待发项下关闭并快速重开，随后批次终结、详情访问及扫尾；到期巨型恢复组及超过单轮上限的多个组，部分清理后中断及人工重试 | 公共 timer 继续工作；独立执行容量有界且无 caller-runs；公平轮转推进；CLAIMED 与 SENDING 恢复区分；FAILED/UNKNOWN/SENDING/SENT 不被当成普通待发重合并；明确 TEMP 的 RETRY 沿原 root 恢复；关闭事务只记录有界持久屏障，批次终结无全组UPDATE，详情按逻辑状态过滤，有限页扫尾，不因重开或扫尾中断复活旧项；真实数据库证明历史清理每轮 root/item/source 上限及轮转，部分清理内容不可读、不可重试复活，未完成及未到保留期组保持不变 |
| TC-027 | REQ-016/REQ-014/REQ-007 | 明确临时故障4h持续入箱→恢复；24h截止前/等于/后、重启、补源、人工retry、永久拒绝、UNKNOWN | 同root有界补源并恢复一封；自动路径不延长deadline；截止边界失败且不自动复活；永久/UNKNOWN分类不被恢复窗口覆盖；人工新窗口有审计 |
| TC-028 | REQ-017/REQ-004/REQ-013 | 开关水位前/等于/后、关闭期间延迟事件、类别恢复/首次验邮/账号恢复、仅改周期/URL/模式、同事件重放 | 新入箱严格比较原始发生时间，水位不被普通配置改动刷新；旧合法队列不误杀，站内与发生时间不变；多实例持锁初始化只补一次 |

负载验证必须记录实际规模、耗时、查询/领取边界与依赖条件；没有吞吐实测不宣称容量 SLA。供应商停机时，应分别验证 worker 暂停导致的积压、明确临时错误重试耗尽和 SMTP 接受结果未知，不能混称为同一种“断网恢复”。

## 8. 2026-12-04 Fork 验收

### 版本与证据来源

- 上游 [#1004](https://github.com/iflytek/skillhub/pull/1004) 最终 `d998ac935301ed90be9854f6cf664bec9a088bd1` 与合并提交 `929f3f1b34a2ddd1739b8ba36715ae34e34173b3` 的 tree 一致。PR 正文保留 `da1ab25d` 的验收矩阵和实际 SMTP、Chrome 记录，历史清理增量固定在 `b388c544`，一键部署 SMTP 修复固定在 `2431907d`。上游记录包含 151 个准备项的真实重启、4 万项／1,040 来源的实际清理，以及 SMTP 451／550／DATA 后断线。旧写入替身在上游单独记录。[清理独立复核](https://github.com/iflytek/skillhub/pull/1004#issuecomment-6358940904) · [上游结案](https://github.com/iflytek/skillhub/issues/978)
- Fork 应用运行输入为 `1774e0f17996a3c75d5719ae94452d3343c01096`。与 `d998ac93` 相比，新增 V122–V135，邮件设置前端及 PostgreSQL 测试入口也有变化。邮件的 V120/V121 和投递实现保持原样。独立 Compose 使用 PostgreSQL 16、Redis、本机 SMTP 捕获器、Silo S3 和合成账号。候选 Server digest `sha256:4484a233f83ee1f365bb7723b737825e567ca16bb253d3fcf250aec079ca51e6`，构建略过 Dockerfile 的 Maven 预取阶段。旧 Server 从功能合入前的 `bdbd30c0c8fbe27354f1ff88e5e186625aaeb612` 源码构建，digest `sha256:da683c7a8976bd6de8c94356b303f4bd22b48883e764794f11a19f5fe2d07bc0`。本轮清单与 Chart 修复未改变应用构建输入。

### TC-023–028 对照

| 用例 | 本轮观察与边界 |
| --- | --- |
| TC-023 多窗口及多实例 | 源码定向 PostgreSQL 测试覆盖同邮箱不同账号、到期窗口、旧 CLAIMED 和迟到项。两个健康的 Java 实例共享队列后，151 个合成窗口保留 151 项并合并 150 个来源，只有根获得一次投递和一次 SMTP 接受。从到期到进入终态为 3.03 秒。千窗口标准另见 TC-024。 |
| TC-024 崩溃与取消 | 在 `PREPARING` 且已提交来源游标后实际终止 Java 进程。新进程沿原根恢复 1,000 个窗口、999 个来源和 1,000 项，只尝试一次，原重试截止时间保持。从到期到进入终态为 23.86 秒，含进程重启。真实发布路径另验证平台关闭再开后旧项以 `SUPPRESSED:0` 结束，关闭期间仅入站内通知，新事件可以发送。SMTP DATA 后断线保持 `UNKNOWN:1`，跨重启及重开仍未再尝试。类别与账号关闭竞争、人工重试和取消屏障由 PostgreSQL 用例覆盖。 |
| TC-025 分页与现权 | PostgreSQL 定向用例覆盖后页首个合法项、最终复核及大组有界扫描。服务和权限用例覆盖分页与现权。实际管理接口以 `size=1` 返回脱敏 UNKNOWN 记录与分类总数，普通账号返回 403。 |
| TC-026 执行与历史清理 | 用实际调度器处理 12 个到期根、4,200 项和 1,440 个来源。首次观测剩 3,200 项，后续轮全部删除，未完成与未到期组保留。夹具准备、进程启动至完成约 26 秒。真实数据库用例验证每轮上限、轮转、部分组读取和重试拒绝及事务回滚。执行器隔离与公平性由定向用例覆盖。运行日志抽查未出现该次验证码或示例正文。 |
| TC-027 临时故障期限 | PostgreSQL 可控时钟用例推进四小时并追加到期窗口，沿旧根恢复且不延长截止时间。候选应用实际 SMTP 451 进入 `RETRY:1`，550 进入 `FAILED:1`。测试仅推进下一次尝试时间后，451 的原批次以 `SENT:2` 恢复，24 小时截止时间保持。真实进程重启也保留了合成的剩余截止时间，真实 DATA 断线进入 UNKNOWN。连续四小时 SMTP 故障实跑和完整期限交错的同 SHA 矩阵仍待确认。 |
| TC-028 接纳水位 | PostgreSQL 用例核对平台、类别与账号各自的水位、持锁初始化及取消竞争。水位之前拒绝，水位时刻及之后按规格接纳。真实发布确认关闭期间站内保留，重开只发送新事件。 |

### 交付条件

- 升级与浏览器。旧应用完成 V119 并创建测试账号。升级至 V135，已配置 SMTP，平台及该账号四类邮件偏好均为 OFF，旧邮箱仍未验证，无历史投递。Chrome 通过本机捕获器收取并输入验证码，确认账号验证成功，保存、重载并确认 DIGEST 后将偏好恢复为 OFF。
- 候选 `e0b13cee` 的 PostgreSQL 16 和 17 执行分别覆盖真实数据库状态、并发、受控 SMTP 协议和邮件 OpenAPI 契约。实际服务的 OpenAPI 重新生成 TypeScript 后与仓库文件逐字节一致。前端完整运行及 Compose/Helm 记录见 [统计验收](../archive/2026-12-05-add-configurable-frontend-analytics/verification.md)。
- 回退。先通过管理 API 关闭平台，停候选应用，再对合成数据失效验邮证明和挑战、抑制未发送项。真实旧映像在已迁移数据库启动并通过既有账号登录，5 张邮件表和 3,156 条投递记录保留，原 PENDING 夹具以 `SUPPRESSED:0` 保留。第二轮给独立合成账号验邮并清除该夹具的本地登录凭据，让旧 Java 进程走实际 bootstrap 写入新邮箱及重建本地登录凭据。邮箱修订号保持 0，5 表和 3,159 条投递记录保留。重升后新登录正常，平台 OFF，证明失效，未完成夹具仍为 `SUPPRESSED:0`，新地址零 SMTP 投递。此场景使用 bootstrap 写入，外部身分提供者另有自己的写入路径。
- Helm。旧 release 沿用缺少 `notificationEmail` 的历史 values 时，原模板中止渲染。`b44be5c9` 修复后，同一隔离 release 成功升级。应用收到了关闭及 60 分钟窗口默认值，后续只改 analytics 配置仅滚动 Web。[实际 Helm 变更](../archive/2026-12-05-add-configurable-frontend-analytics/verification.md#fork-rerun-on-2026-12-04)
- 业务事件提交到异步入箱前仍有丢失窗口。SMTP 捕获器只证明协议接受或故障分类。企业收件箱、正式部署、复审和最终候选 CI 另有交付状态。

### PostgreSQL 定向复跑

在有 Java 21 和 Docker 的隔离环境内执行以下命令。Testcontainers 创建独立数据库。验收容器也设置了 Docker 主机地址和 API 版本以接入本机 Docker。

```bash
cd server
./mvnw -B -pl skillhub-app -am test \
  '-Dtest=*NotificationEmail*,SmtpNotificationEmailSenderTest' \
  -Dsurefire.failIfNoSpecifiedTests=false \
  -Dskillhub.test.postgres.image=postgres:16-alpine
./mvnw -B -pl skillhub-app -am test \
  '-Dtest=*NotificationEmail*,SmtpNotificationEmailSenderTest' \
  -Dsurefire.failIfNoSpecifiedTests=false \
  -Dskillhub.test.postgres.image=postgres:17-alpine
```

以下为 `e0b13cee` 两次实际运行的脱敏汇总。

| Testcontainers 镜像 | 测试数 | 失败 | 错误 | 跳过 | Maven |
| --- | ---: | ---: | ---: | ---: | --- |
| `postgres:16-alpine` | 167 | 0 | 0 | 0 | BUILD SUCCESS |
| `postgres:17-alpine` | 167 | 0 | 0 | 0 | BUILD SUCCESS |

### 仍待验证

- 保留完整同 SHA 逐 REQ 的正式矩阵、四小时实际 SMTP 故障、容量实测、独立审核和 CI 收尾。入箱之前的可靠性改造仍需产品决策。失败与积压观测已进入下节的后端试点。

## 9. 2026-12-05 失败与积压观测试点

基线 `44aae28abc27261dd8dc7b6e638ab0054fe383cc`，通过本机分支差异审查。下列测试对应此基线叠加五个后端源码及测试文件，按排序路径的 SHA-256 清单再取 SHA-256 为 `3d50129799f397fdab6344896135a94e3d8d00e7bb511e852f3492d4b912d7bc`。本节记录 REQ-009 的 SCN-034 和 SCN-035 验收证据。既有 SMTP 与千窗口实际进程测试见第 8 节。

| 用例 | 本轮观察 |
|---|---|
| SCN-034 失败与积压 | 隔离 PostgreSQL 的合成数据同时包含未来窗口、退避、准备、领取、发送、到期边界、期限耗尽、永久拒绝、UNKNOWN、并入和正在清理。观测为 3 个到期批次、最老等待 120 秒、2 个 FAILED、1 个重试耗尽和 1 个 UNKNOWN。7 个预设状态为唯一业务标签。故意在独立副本移除下次尝试时间条件后，测试检出 4 个到期批次，Maven 失败。 |
| SCN-035 初始、超时与恢复 | 首次采样前 `sample_up` 为 0，数量和年龄为 NaN。用独立事务锁定表，采样语句超时，指标抓取继续读取旧值，采样状态变为 0，样本年龄为 60 秒。释放锁并提交后，以同一运行中的采样器恢复，采样状态为 1，到期积压清零并看到新 FAILED。 |
| SCN-035 执行隔离和访问控制 | Spring 隔离上下文中采样、SMTP 和历史清理同时阻塞，公共 timer 仍可运行；各触发 1,000 次后工作队列仍为 0。Spring HTTP 集成中默认端点隐藏，显式暴露后授权会话成功并返回新指标，普通账号 403，匿名 401。 |

复跑使用 Java 21、Maven reactor 和 Testcontainers。分别将以下命令的 `PG_IMAGE` 设为 `postgres:16-alpine` 和 `postgres:17-alpine`。

```bash
cd server
./mvnw -B -pl skillhub-app -am test \
  '-Dtest=*NotificationEmail*,SmtpNotificationEmailSenderTest,PrometheusSecurityTest,BusinessMetricsSecurityTest' \
  -Dsurefire.failIfNoSpecifiedTests=false \
  -Dskillhub.test.postgres.image="$PG_IMAGE"
```

| Testcontainers 镜像 | 通过测试数 | 失败 | 错误 | 跳过 |
|---|---:|---:|---:|---:|
| `postgres:16-alpine` | 173 | 0 | 0 | 0 |
| `postgres:17-alpine` | 173 | 0 | 0 | 0 |

指标是同一数据库的持久快照。采样失败及陈旧可辨认。持续 SMTP 事故中的真实容量、整套日志脱敏交付、企业邮箱收件及正式环境的告警配置仍待验证。[运维指标与口径](../../../docs/notification-email.md#监测失败与到期积压) · [Agent 后端试点复核](../archive/2026-12-05-harden-agent-spec-context/verification.md)

**SCN-035 的网络故障补验。** `8c7687b5` 在独立复审 R2-01 中失败。隔离 PostgreSQL 17 丢弃已建立采样连接的查询回复后，7 秒时采样线程仍在等待，`sample_up=1`，失败数停在旧值 0，数据库此时已记录 1 个 FAILED。旧连接关闭后才可继续采样。对应回归测试以本地 TCP 中继制造相同故障，验证 JDBC 读超时后 `sample_up=0`、旧值和样本年龄保留，后续触发使用新连接看到 1 个 FAILED，无需重启或人为关闭原连接。本机与独立复审结果按 [Draft PR #53](https://github.com/lunklin/skillhub/pull/53) 当前提交记录。
