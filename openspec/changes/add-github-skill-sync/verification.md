# GitHub 技能同步验证说明

正式预期来自三个 [Spec](specs/) 以及 [统一管理合同](unified-admin-contract.md)。本文件说明可复现的验证入口；运行日志、截图、临时账号和部署方凭证不属于公共文档。历史测试结果不能替代当前提交与当前 main 整合后的验收。

## 本地检查

从仓库根目录执行已有工具链：

```bash
make test-backend
make typecheck-web
make lint-web
make test-frontend
make build-frontend
(cd github-sync-go && go test -count=1 ./... && go vet ./...)
openspec validate add-github-skill-sync --strict
bash scripts/tests/validate-release-config-test.sh
bash charts/skillhub/tests/configuration-contracts.sh
```

后端定向测试必须包含 `-am`，不能使用本机旧模块产物替代依赖构建。Go 普通测试不访问 GitHub；显式公网用例和 Go–Java HTTP 互操作入口见 [Go README](../../../github-sync-go/README.md)。数据库、MinIO、并发及重启用例需要 Docker；条件跳过必须独立报告，不能计为通过。

## 集成验收范围

| 范围 | 必须观察的行为 |
| --- | --- |
| 初始化与迁移 | main V1–V75 原 checksum 保持；新 V76–V119 唯一且连续；空库与 main 旧库可升级；保留标识冲突明确拒绝、不接管原数据 |
| 发现与来源 | 指定仓库、指定账号、自定义规则、官方探索；候选按仓库 ID 去重、多个出处保留；TEAM 权限与可见性隔离 |
| 执行与恢复 | 分页和检查点原子、超限与不完整结果保留缺口、树枚举失败隔离、固定 commit、租约接管和旧租约拒绝 |
| 容量与额度 | 包/文件/临时卷上限、水位回落后的当前内容重核、多个 Token 不累加额度、配置池不可用时等待而不回退匿名 |
| 暂停与配置 | 平台暂停不影响 TEAM、在途任务安全确认、已接收包继续处理、探索停用不停止已登记来源、版本冲突和 CSRF 拒绝 |
| 包与审核 | 本地和 S3 模式实际上传、摘要复核、真实扫描、独立同步队列、批准/拒绝、更新待审不替换已发布版本、普通审核行为保持 |
| 浏览器与性能 | 三页签及抽屉、按需正文/差异和缓存、深浅主题与窄屏、大列表服务端分页、响应大小/延迟/数据库执行计划 |
| 安全与升级 | API/日志/指标不泄漏凭证或正文；Java/Go 配套升级能力门；最终镜像与验收提交一致 |

最终交付应使用隔离的 release Compose、MinIO 与 Scanner，记录实际提交、配置生效、迁移历史、业务断言及清理结果。配置和启动命令见 [管理员手册](../../../docs/github-sync-operations.md)。不要把编译、mock 响应、历史样本或条件跳过当作部署与公网采集通过。

## 6.1 部署演练（2026-12-04）

基准为 `13fc0dcc`。Go 从该版本的 Dockerfile 构建，Java 复用 `6682b0e7` 镜像，Scanner 复用 `c6911c6f` 镜像。两者各自的源码目录与基准相同。使用隔离 Compose 项目和 kind 集群。测试仓库、账号、服务密钥和 GitHub 凭证均为临时演练数据。

| 场景 | 实测结果 |
| --- | --- |
| 开发与发布入口 | 开发命令连接隔离 Java。staging 与两个 release 项目在默认配置下无 Go worker。启用 profile 后，各 worker 的就绪检查通过。两个 release 数据库从空库迁移至 V135 |
| 密钥及出站代理 | Java 拒绝错误的服务身份。管理接口可保存 GitHub 凭证而不在读回中暴露 Token。真实 Go 和 Git 经受限代理读取合成 API 和 Git 仓库。代理只收到 GitHub 和 API 主机的请求。内部 Java 和 S3 上传成功，未使用代理例外列表 |
| 容量与恢复 | 本地及 S3 各使用 96 MiB tmpfs。8 MiB 单仓库预算触发 `RETRY_WAIT / CAPACITY`，零收件。停止 Go、提高预算至 64 MiB 后，任务沿同一固定 commit 续跑。演练仅将隔离任务的下次重试时间提前 |
| 收件与审核 | 本地走 `LOCAL_STREAM`，S3 兼容存储走 `S3_PRESIGNED_PUT`。两边各接受两个路径，Scanner 后续处理后均进入同步待审队列。目标命名空间零发布 |
| 在途停机 | 本地模式在第二个合成 commit 的首包已持久收件后停止 Go。隔离库中仅提前该租约的到期时间。重启后使用新租约继续相同 commit，保留首包收件 ID，接受剩余路径 |
| Kubernetes | kind 中以基础 Kustomize 启动应用，再单独安装 Go Deployment。Helm 先安装默认关闭的应用，再启用单副本 Go。两条路径均验证 96 MiB 内存卷、服务身份就绪和 GitHub 凭证密钥注入。移除可选 Deployment 或关闭 Helm 的开关后，Java 仍通过就绪检查 |
| 镜像矩阵 | 按工作流构建 `linux/arm64` 和 `linux/amd64`。两种镜像均启动实际 worker 并通过连向 Java 的就绪检查。amd64 在 ARM 主机使用模拟执行 |

演练修复了两个配置入口。Helm 的 YAML 文件可能将大整数渲染为科学记数法，Go 拒绝该格式。模板现以十进制整数输出，并用 values 文件回归。基础 K8s 现将匿名下载签名密钥从 Secret 传给 Java，示例省略未启用的 OAuth 与 Redis Sentinel 键。修复后复验 Helm 与 Kustomize 的实际就绪及凭证写入。

Go 测试、发布配置校验器回归、Helm lint、Helm 配置契约和 OpenSpec strict 通过。演练使用 PostgreSQL、Redis、Scanner 及所选对象存储。GitHub 流量由隔离代理转到受控仓库，未验证公网速率、真实 Token 或生产容量。已清理隔离容器、数据卷和 kind 集群。应用镜像未发布。

## 验证边界

持续公网召回、长期容量、所有旧二进制混跑及反向数据库降级需要各自独立验收；本地功能用例不能给出这些保证。搜索受 GitHub 索引、结果上限和额度限制，不承诺全站穷尽或生产 SLA。完整任务完成状态保留在 [tasks.md](tasks.md)，延期项保持未完成。
