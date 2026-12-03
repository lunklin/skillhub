# PR #30 驗收與部署結案

2026-12-03（UTC+8）完成單欄展示欄位繼承修正與 REQ-OWN-01–07 權限補驗。本次交付已完成驗收、合併及正式部署。[PR #30](https://github.com/lunklin/skillhub/pull/30) · [權限矩陣](permission-matrix.md)

## 驗收與合併

- 驗證提交 `a9ab50c013e51cd0e1b7cb7264067744bf9f1df5` 與合併提交 `07d5f6ca4edea524bf1c5a9f0ec7541b0e5f0cfc` 的 Git tree 相同。合併前 GitHub CI 未回報，經使用者授權採用同版的本機驗證。[合併提交](https://github.com/lunklin/skillhub/commit/07d5f6ca4edea524bf1c5a9f0ec7541b0e5f0cfc)
- 本機定向回歸通過後端 552 項、Web 189 項及 CLI 55 項。OpenSpec strict 驗證通過。隔離環境完成 38 次 Session／PAT 寫入拒權，核對固定版 CLI 安裝、移除成員後的唯讀行為、Suite 跨空間綁定及推廣關聯。[權限矩陣](permission-matrix.md)
- 正式映像在隔離 PostgreSQL 16 與掃描器上重跑 9 種 multipart 提交，讀回審核快照、公開版隔離、原始檔案及撤下回退。Chromium 重驗只恢復概述時會保留自訂摘要。隔離環境已清理。[單欄提交驗收](../2026-12-03-unify-review-workbench/acceptance.md#單欄提交重驗)

## Mac mini 正式部署

以合併提交的 Dockerfile 建置 `linux/arm64` 映像，沿用既有 Docker Compose 切換 Server 與 Web。部署於 2026-12-03 07:33:06（UTC+8）完成，07:33:38 讀回兩個容器均為 `healthy`。正式入口為私有 Tailnet HTTPS `18443`，轉發到主機 `127.0.0.1:18080`。

| 項目 | 部署後結果 |
| --- | --- |
| Server 映像 ID | `sha256:991d2d26d5c09d71560e701d33edea23baa21f4c631a3c0f1bda9d190beeb6b9` |
| Web 映像 ID | `sha256:3dc896ded19f3bc0bd63241a45ea1450a6615ebe73b14210ef67def21d415a07` |
| 健康與入口 | Server 健康端點回 `UP`。首頁、靜態入口資產、登入能力及 Registry 搜尋回 `200`。匿名身分及發布預檢回 `401`。讀回運行中的 JAR 與對外提供的入口資產，均與新版映像一致。 |
| 資料庫與發布管制 | 受管遷移路徑 `classpath:db/managed-v132` 維持 V135，切換前後 136 筆 Flyway 紀錄逐筆相同。受管發布設定與既有審核標記均保留。PostgreSQL、Redis 及掃描器均健康。 |
| 備份與回退 | 切換前備份 PostgreSQL 與套件卷，已驗證備份可讀及 SHA-256。回退點為 `3f73ccd71933a234335fe566820ae2660984569d` 的 Server 與 Web 映像及原 Compose 設定，沿用 V135。原始部署收據與備份保存於主機的私有營運紀錄。 |

更新前已開啟的發布表單須重新載入，才能送出逐欄恢復的請求表示。[發布表單設計](../2026-12-03-add-skill-presentation-fields/design.md) · [受管發布與回退手冊](../../../../docs/managed-skill-submission.md)

完整搜尋、後續推廣更新與原生操作的人工驗收，仍由展示欄位變更追蹤。完整所有權協作與交接則由原需求追蹤。[展示欄位結案驗收](../2026-12-03-add-skill-presentation-fields/acceptance.md) · [所有權協作需求 #732](https://github.com/iflytek/skillhub/issues/732)

## 後續權限驗收與歸檔基準

第 4 輪獨立覆核以 `4ce6f87d` 通過。PR #33 的合併提交 `d985001e` 已納入 Mac mini 部署版本 `d494912c`，正式入口與健康讀回見 Skill Suite 部署紀錄。[PR #33](https://github.com/lunklin/skillhub/pull/33) · [Mac mini 部署紀錄](../2026-12-03-add-skill-suites/deployment.md)

本 fork 此次歸檔的契約保留已移出 TEAM 的當前所有者受控唯讀。上游 PR #1134 採用移出後停止所有者的內部讀取權限。兩者的政策差異記錄於此，所有權協作及交接繼續由需求 #732 追蹤。[本 fork 主規格](../../../specs/skill-owner-membership-access/spec.md) · [上游 PR #1134](https://github.com/iflytek/skillhub/pull/1134) · [需求 #732](https://github.com/iflytek/skillhub/issues/732)
