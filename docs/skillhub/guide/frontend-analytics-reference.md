---
description: "查阅动作标识、监听规则、统计代理、供应商字段及隐私边界。"
---

<a id="接口与隐私契约-英文"></a>

# 前端动作统计接口与隐私契约

部署、初始化、升级、停用及验收见[详细接入指南](./frontend-analytics-guide.html)。本页定义事件、模块、配置及隐私边界。Docker Compose 和 Helm 中的统计组件随 Web 提供。业务组件只标记动作。未配置、配置无效、关闭或未授权时，启动代码保留配置检查，采集模块、SDK 和请求均保持停用。

## 契约与覆盖范围 {#contract-and-scope}

`data-analytics-id` 表示固定的动作类别。它不包含某次事件、资源或用户的唯一标识。动作表示意图，结果由业务流程确认。ID 使用小写英文及点号，匹配 `^[a-z]+(?:\.[a-z]+){2,}$`。已发布含义保持一致。含义变更时创建新 ID，重命名或移除需审查清单差异并记录于发行说明。

清单由源码 AST 生成，覆盖首页、搜索、技能、套装、发布、审核、治理、命名空间、GitHub 集成、通知、偏好、账号、认证、管理及导航。分支使用有限的字面量，禁止拼入资源、slug、版号、账号、供应商、角色或后端值。导航类别来自静态源码。Portal 和列表可以复用 ID。清单统计源码标记，业务事件量及采集覆盖另按配置、访问条件和实际请求核验。

在已安装依赖的仓库根目录执行核对。

```sh
node web/scripts/analytics-manifest.mjs
# 审查本次有意修改的源码后再写入清单。
node web/scripts/analytics-manifest.mjs --write
pnpm -C web test src/app/analytics-manifest.test.ts src/features/analytics
```

[动作标记清单](https://github.com/iflytek/skillhub/blob/main/docs/frontend-analytics-manifest.json)

### 八个兼容动作的含义 {#original-eight-compatibility-meanings}

| ID | 记录的动作 |
| --- | --- |
| search.query.submit | 浏览器实际提交搜索表单 |
| skill.card.open | 卡片点击或已有 Enter、Space 激活 |
| skill.detail.render | 已加载的详情结构标记，浏览量另行定义 |
| skill.download.request | 尝试下载，原权限及状态检查仍可能拒绝 |
| skill.command.copy | 尝试复制命令 |
| skill.prompt.copy | 尝试复制提示 |
| skill.publish.request | 尝试提交发布、更新或重提，单独保存头像走自身流程 |
| skill.publish.confirm | 继续确认具体的发布警告 |

SkillHub 和 ClawHub 的安装方式页签使用各自的分类，复制命令的含义保持一致。可见范围和业务模式使用固定类别，字段值来自静态定义。

## 原生事件的观察边界 {#native-observation-policy-and-limits}

标记本身不会派发事件。每次事件取最近的语义目标。监听保留浏览器默认行为、传播、焦点、历史、权限及业务处理。

- 表单使用 `submit`。点击提交与 Enter 都汇入提交；浏览器校验拒绝时可能没有事件。输入和清空各自独立。
- 普通按钮和链接用 `click`，包含浏览器生成的键盘点击。跳过 `disabled`、`aria-disabled` 和 `data-disabled`。
- 已有 Enter、Space 处理的 `DIV role=link` 卡片另观察 `keydown`，忽略长按重复、输入法和组合键。原生按钮仅计其生成的点击。
- 页签方向键、Home、End 生成的点击只计一次。已有鼠标专用入口保持原键盘行为。
- 选择器、高亮、文件选择和拖放均有各自的动作边界。当前有限规则未覆盖选择、文件、拖放和裁剪。输入文字、选项值、键盘内容及文件名不进入采集事件。
- Radix 的实际选择可能经 Portal 的 `pointerup`、Enter 或 Space，也可能由触发器的 typeahead 完成。按下触发器不能证明已选择。
- 取消和关闭使用显式操作。Escape、罩层、路由卸载、浏览器返回及系统文件窗口取消不一定被标记捕获。是否中断请求由工作流结果判定。

Portal 在文档树上委派。组件转发调用者提供的 ID。嵌套的无标记交互不归给祖先卡片或表单。临时生成的下载链接不代表新的用户动作已完成。SPA 分类、授权变更和浏览量去重使用独立策略，完整 URL 和查询串不参与。

## 产品实现与接口 {#single-product-source-and-interfaces}

观察器在 `web/src/features/analytics/skillhub-intents.mjs`。

- `observeSkillhubIntents({ root, rules, onIntent })` 返回停止函数。省略回调时不安装监听，导入模块本身不执行操作。
- `DEFAULT_RULES` 固定 12 条。省略 `rules` 时使用默认值，显式规则替换默认值，空对象不采集。
- `resolveRules(rules)` 纯计算，返回 `{ active, skipped: [{ id, reason }] }`。无效容器的跳过项使用 `id:null`，且无 active 规则。未列入清单的 ID 仍按语法检查。无效 ID 或类型仅跳过该项。
- `click` 排除 FORM、SELECT、TEXTAREA 和非按钮 INPUT。 `submit` 限 FORM，`card` 限 `DIV role=link`。宿主检查在实际观察时执行。
- 意图结构为 `{ id, event }`，`event` 为 click、submit 或 keydown。同版本增加字段时须为白名单静态可选字段，调用者忽略未知项。破坏性变更使用新合同。
- 同一根节点重复初始化保留首个回调和规则，并返回原停止函数。更换配置须停止再启动。停止幂等，旧停止函数不能移除新监听，嵌套观察器共享事件去重。
- 回调抛错或拒绝时，业务操作仍继续。观察器自身没有网络、Cookie、存储、身份及历史接口。

控制器管理授权、规则和生命周期。注册表校验供应商公开配置。Factory 延迟导入，并在取消时阻止晚到模块创建 SDK。适配器提供 `send(intent) -> Promise<void>` 与 `stop()`。发送错误由适配器处理。

Loader 在 React 首次提交后执行。在授权的当前页可调用 `window.skillhubAnalytics.start()`，`stop()` 立即关闭观察。全局 `enabled=false` 时调用 start 也不会启用。更改部署变量后需重建 Web，旧标签页刷新后读取新配置。

## 配置与代理 {#configuration-and-proxy}

`SKILLHUB_WEB_ANALYTICS_CONFIG` 为 JSON。字段包含布尔型 `enabled`（默认 false）、静态 `adapter`、`consent`（默认 denied）、有限 `rules` 及供应商公开配置 `adapterConfig`。Umami 只接受网站 UUID。DataFinder 接受 1 至 2147483647 的整数 `appId` 及可选 `product`（`^[a-z][a-z0-9_]{0,31}$`，默认 skillhub）。App Key 不属于浏览器配置。启动解析器限制为 64 KiB 与 32 层并拒绝重复键。配置无效只停用统计，日志仅显示字段。

`SKILLHUB_WEB_ANALYTICS_UPSTREAM` 是 Web 部署专用 HTTP 或 HTTPS origin，不包含凭据、路径、查询、片段、空白或可注入字符。BusyBox 校验部署字段，Base64 将 JSON 作为数据写入原有 `no-store` 的 `runtime-config.js`，浏览器配置不包含上游。

<a id="supported-sub-path-mapping"></a>

同源前缀为 `/_skillhub-analytics/`。浏览器加 Web base path，Nginx 仅剥除一次。Umami 只开放 `script.js` 和 `api/send`，DataFinder 只开放 POST `list`。其余路径返回 404。启用但待授权的页面保留代理入口供 start 使用，默认无采集请求。

代理在请求时解析 DNS，HTTPS 使用正确 SNI 和系统 CA 校验证书。代理向采集器转发前移除 Cookie、Authorization、Referer，并隐藏 Set-Cookie。API 和认证路由、100 MiB 上传限制、TLS、业务缓存及权限继续使用原配置。

## 隐私与集成方式 {#privacy-and-integration-modes}

只发送静态 ID、事件类型及以下适配器字段。排除文本、HTML、表单和选项值、剪贴板、URL、查询及片段、Cookie、账号、验证码、令牌、私有路径、文件名、审核意见及裁剪数据。Test ID 可能包含资源标识，不用于事件字段。

### Umami

固定 SDK 版本为 3.4.1，脚本只手工采集。发送前仅保留 `{type:'event',payload:{website,name,data:{event}}}`，website 须与配置匹配，name 须符合 ID 规则且最多 50 字符。浏览量、身份、性能、上下文及额外数据丢弃。值只读取一次。不可枚举的 `toJSON` 在 fetch 派发时重新检查停止，SDK 升级要复验序列化顺序。已开始的请求可能完成。

加载期间内存最多保留 20 条有效意图，等待三秒。超出容量、失败、超时或停止即丢弃。就绪后请求独立且有超时，无持久队列和重试。页面使用单一 Umami tracker。SDK 具有页面权限，须审核并固定来源、访问及保留设置。

IP、User-Agent、Origin 仍到达平台。SDK 在净化前读取 URL、标题、referrer 和 localStorage 开关。平台收到 website、真实 hostname 和会话缓存头，可从传输元数据推断设备、地域与会话。固定 3.4.1 缺少 URL 时保存空路径和查询，hostname 回退为 localhost。页面到 Web 的日志须独立审核。

### DataFinder

通过同源 fetch POST `/list` 发送一个事件的 JSON 数组，使用 keepalive，省略凭据与 referrer。内置适配器直接发请求。发送与解析共用三秒期限，无重试或持久化。验收检查 HTTP 成功以及 `e=0`、`sc=1`。事件名保留点号，`params` 是 `{"event":"click"}` 一类 JSON 字符串。

`header.custom` 仅含 product 和 module。module 来自已加载路由器的匹配模板 `routesById[routeId].fullPath`，发送时读取。模板不含实例化路径、参数、查询或片段。无匹配时使用 `other`，统计模块无需预先加载路由器。

`user_unique_id` 与 `web_id` 共用随机 UUID v4。支持 `crypto.randomUUID` 时用该 API，否则用 `crypto.getRandomValues`。存于 localStorage 的 `skillhub.analytics.datafinder.browser-id`。遇到无效旧值重新生成，存储不可用时当前页使用内存 ID。停用或待授权状态不访问该键；清除该键会轮换持久 ID。ID 可区分浏览器访问，和 SkillHub 账号独立。IP、User-Agent、Origin 属传输元数据。代理保留浏览器 User-Agent。App Key 不在此适配器设置及发送范围内。

部署及关闭参见[详细接入指南](./frontend-analytics-guide.html)。新增适配器须审查代码、注册表校验、取消机制、最终请求字段及代理入口。
