# 權限與審核補驗

2026-12-03 使用 `2629d021` 的 Java 21 Server、CLI 和 Web。固定的隔離環境使用 PostgreSQL 16、Redis、檔案儲存及掃描器，全部帳號、命名空間和套件均為合成資料。

| 變更 | 本輪已執行 | 剩餘驗收 |
|---|---|---|
| [已發布技能可見性](../change-published-skill-visibility/tasks.md) | 真實 HTTP 縮小公開範圍後，匿名詳情拒絕且搜尋未列出技能。依次驗證擴大範圍期間保留私有、拒絕與撤回不放行、核准恢復公開。技能 ID 與同一發布版本 ID 保留。PostgreSQL 定向測試另驗陳舊索引、互斥、鎖及回滾。 | 管理清單的翻頁與無權關聯，以及可見範圍表單的完整瀏覽器操作。 |
| [移除成員的既有所有者](../clarify-skill-ownership-transfer/tasks.md) | 正常成員發布兩個版本。移除後，原所有者仍能讀取、下載舊固定版，Session 與具 `skill:manage` 的 PAT 改範圍均遭拒。普通外部帳號也無法讀取。停用後 Session／PAT 都無法下載；恢復帳號仍唯讀，重新加入後才可維護。管理員依原流程完成移除前的待審申請。 | 全部寫入口、Suite 綁定與跨空間維護操作的固定提交矩陣，以及原所有者的瀏覽器手驗。多人協作與交接仍由 [#732](https://github.com/iflytek/skillhub/issues/732) 和 [PR #797](https://github.com/iflytek/skillhub/pull/797) 跟蹤。 |
| 統一審核工作台 | Chromium 8 項使用真實 API，包括命名空間隊列與舊、新詳情入口、審核分頁、狀態篩選、Web 發布與駁回後重提。加入 GitHub 已發布來源及無來源技能的情境，OpenSpec strict 通過。GitHub 來源卡另有 7 項元件測試。 | 同一瀏覽器環境的 GitHub 群組批次決定、返回狀態完整矩陣及人工驗收交接。 |
| [簡介與概述](../add-skill-presentation-fields/tasks.md)及[展示名稱](../refine-display-name-publishing/tasks.md) | 真實審核詳情呈現待審摘要與有效概述，公開詳情仍顯示原版。核准後公開摘要更新，撤下新版本後讀回原名稱、摘要與版本。兩版下載的 `SKILL.md` 都與上傳檔逐位元組相同。 | 單欄繼承見下。展示欄位的推廣結果與完整搜尋、權限矩陣仍需補驗。 |

## 單欄提交的契約缺口

以已發布的自訂摘要及概述作基準。兩欄皆省略時，API 會繼承兩個自訂值。只送 `shortDescription` 時，待審概述改用新包的 `SKILL.md`，省略的展示名稱也會採新包預設值。現有 Web 表單在使用者選擇一欄用包預設、另一欄用自訂時，會送出同樣的單欄 payload。若 API 要區別「省略時繼承」與「明確回到包預設」，需先定義兩者的請求表示。本輪保留既有行為及未通過的單欄繼承驗收。

## 重驗入口

- `SkillVisibilityPostgresTest`、`SkillOwnerAccessPolicyTest`、`TokenCapabilityFlowIntegrationTest` 和 `JpaReviewQueueQueryRepositoryTest`。
- `web/e2e` 的 `namespace-review-detail-access`、`namespace-reviews-data`、`reviews-pagination`、`publish-flow-ui` 及 `rejected-version-republish`。
- 在隔離環境依序以維護者、審核員、普通外部帳號開啟同一固定版技能。從「我的技能」縮小範圍，再送出擴大申請。在「審核中心」核對原範圍、目標、掃描結論與有效展示欄位。最後重新查詢匿名搜尋、固定版與下載。
