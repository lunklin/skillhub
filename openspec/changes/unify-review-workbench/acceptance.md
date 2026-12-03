# 權限與審核補驗

2026-12-03 使用 `2629d021` 的 Java 21 Server、CLI 和 Web。固定的隔離環境使用 PostgreSQL 16、Redis、檔案儲存及掃描器，全部帳號、命名空間和套件均為合成資料。

| 變更 | 原候選已執行 | 本次補驗與待辦 |
|---|---|---|
| [已發布技能可見性](../change-published-skill-visibility/tasks.md) | 真實 HTTP 縮小公開範圍後，匿名詳情拒絕且搜尋未列出技能。依次驗證擴大範圍期間保留私有、拒絕與撤回不放行、核准恢復公開。技能 ID 與同一發布版本 ID 保留。PostgreSQL 定向測試另驗陳舊索引、互斥、鎖及回滾。 | 管理清單翻頁、送審表單、跨空間 Suite 綁定，以及喪失成員資格後隱藏推廣來源均已補驗。 |
| [移除成員的既有所有者](../clarify-skill-ownership-transfer/tasks.md) | 正常成員發布兩個版本。移除後，原所有者仍能讀取、下載舊固定版，Session 與具 `skill:manage` 的 PAT 改範圍均遭拒。普通外部帳號也無法讀取。停用後 Session／PAT 都無法下載。恢復帳號仍唯讀，重新加入後才可維護。管理員依原流程完成移除前的待審申請。 | [權限矩陣](../clarify-skill-ownership-transfer/permission-matrix.md) 補上寫入口、Suite、CLI 和 Chromium。多人協作與交接仍由 [#732](https://github.com/iflytek/skillhub/issues/732) 和 [PR #797](https://github.com/iflytek/skillhub/pull/797) 跟蹤。 |
| 統一審核工作台 | Chromium 8 項使用真實 API，包括命名空間隊列與舊、新詳情入口、審核分頁、狀態篩選、Web 發布與駁回後重提。加入 GitHub 已發布來源及無來源技能的情境，OpenSpec strict 通過。GitHub 來源卡另有 7 項元件測試。 | 同一瀏覽器環境的 GitHub 群組批次決定、返回狀態完整矩陣及人工驗收交接。 |
| [簡介與概述](../add-skill-presentation-fields/tasks.md)及[展示名稱](../refine-display-name-publishing/tasks.md) | 真實審核詳情呈現待審摘要與有效概述，公開詳情仍顯示原版。核准後公開摘要更新，撤下新版本後讀回原名稱、摘要與版本。兩版下載的 `SKILL.md` 都與上傳檔逐位元組相同。 | 單欄與首次推廣的展示值、原始檔案已重驗。完整搜尋及後續推廣更新仍由原變更追蹤。 |

## 單欄提交重驗

在原候選重現只送摘要會使概述回退到包內文件。修正後，非空值是本次覆寫，省略欄位優先讀取新包中同欄位的明確 metadata，再繼承當前發布版的自訂值。空值或純空白明確使用新包預設。整組省略和 `resetPresentation=true` 沿用原規則。[規格](../add-skill-presentation-fields/specs/skill-presentation/spec.md)

本次候選通過九種 Session／PAT multipart。審核詳情讀回本次有效值、繼承來源與發布前的公開隔離。比對核准版的原始 ZIP 檔案，撤下後讀回原摘要及固定版。Chromium 另實跑「恢復包內概述」並核對後端保存的摘要覆寫及概述預設。

2026-12-03（UTC+8）完成 PR #30 的單欄繼承及權限補驗交付。合併版 `07d5f6ca` 的 Server 與 Web 已在 Mac mini 部署並通過健康檢查。正式映像亦在隔離環境重驗上述九種提交及 Chromium 表單操作。[正式部署與結案](../clarify-skill-ownership-transfer/deployment.md)

## 重驗入口

- `SkillVisibilityPostgresTest`、`SkillOwnerAccessPolicyTest`、`TokenCapabilityFlowIntegrationTest` 和 `JpaReviewQueueQueryRepositoryTest`。
- `web/e2e` 的 `namespace-review-detail-access`、`namespace-reviews-data`、`reviews-pagination`、`publish-flow-ui` 及 `rejected-version-republish`。
- 在隔離環境依序以維護者、審核員、普通外部帳號開啟同一固定版技能。從「我的技能」縮小範圍，再送出擴大申請。在「審核中心」核對原範圍、目標、掃描結論與有效展示欄位。最後重新查詢匿名搜尋、固定版與下載。
