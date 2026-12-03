# 技能簡介、概述與展示名稱部署紀錄

2026-12-03 22:59:20（UTC+8），Mac mini 的 `skillhub-local` 正式服務完成 Server 與 Web 更新。正式入口為私有 Tailnet HTTPS `18443`，轉發至主機 `127.0.0.1:18080`。[PR #38](https://github.com/lunklin/skillhub/pull/38) · [驗收紀錄](./acceptance.md)

## 交付版本

- 獨立覆核候選 `5a0dceae910251281f3fd46943eabbc68a93598a` 與合併版的 Server、Web、CLI 逐檔一致。
- PR head 為 `da126b5b5df67e111c42fffdfaf43d3fad161570`，合併提交為 `6682b0e712d716bb4fce4b79d144082a3e160100`，兩者 Git tree 一致。使用者人工驗收通過後授權合併。GitHub CI 當時未回報，依授權採用本機驗證。[合併提交](https://github.com/lunklin/skillhub/commit/6682b0e712d716bb4fce4b79d144082a3e160100)
- 正式 Server 與 Web 均標記合併版 `managed-6682b0e712d7`。兩個 `linux/arm64` 映像的檔案層與隔離驗收映像逐層一致。

| 項目 | 正式環境讀回 |
| --- | --- |
| Server 映像 ID | `sha256:c7e13456fa5cdc9a7d15025bf73d8d53664322259eece436ff81185bec4c46c4` |
| Web 映像 ID | `sha256:f8bc9559ceacf3e6c20f06e88a06040fd979bcc2b6f600fe9f5ed9f6c82f08e2` |
| 產物 SHA-256 | 運行中的 JAR 為 `59d50622978ee7e8c9efd98b8212b744adf91d4da49db5ddb7ead16d993e4629`。Tailnet 提供的入口 JavaScript 為 `05c39d48732475fd9c85fd6fcf642a46227f82f071f8befe44f39f7ff59fffde`，與正式容器及隔離驗收讀回相符。 |
| 服務健康 | Server 回 `UP`。Server、Web、PostgreSQL、Redis 及掃描器均健康。Tailnet 首頁、登入能力、Registry 與 Suite 搜尋均回 HTTP 200，匿名身分檢查回預期的 HTTP 401。 |
| 固定版讀取 | 正式抽驗一個公開技能的精確版本，原生詳情、檔案清單及 `SKILL.md` 可讀。ClawHub 精確版的展示名稱及檔案雜湊與該版快照相符，下載資格為真。歷史版 CLI 安裝及私人版仍有待發布更新時的快照隔離由隔離驗收覆蓋。 |
| 資料庫及發布管制 | Flyway 採用 `classpath:db/managed-v132`，V135 共 136 筆遷移紀錄，切換前後逐筆一致。已核對既有受管發布設定、審核標記及服務配置。 |
| 備份及回退 | 切換前 PostgreSQL 與套件卷備份的可讀性及 SHA-256 已核對。應用回退點為 `d494912cf63d901ab96be98627be7f30fc36ed3e` 的 Server、Web 映像及原 Compose 設定，使用 V135 資料庫。 |

## Preview 關閉

2026-12-03 23:00:00（UTC+8），正式驗收通過後關閉 `skillhub-presentation-final-d8uu70uk`。隔離專案的 7 個容器與網路已移除，`127.0.0.1:64556` 已停止監聽。關閉後再次讀回 Server 健康 `UP` 與正式 Tailnet 首頁 HTTP 200。

部署、備份與關閉的主機收據保存在私有營運紀錄 `prod-main-6682b0e7.OvFWcf5a/deployment-receipt.json`。[受管發布與回退手冊](../../../../docs/managed-skill-submission.md)
