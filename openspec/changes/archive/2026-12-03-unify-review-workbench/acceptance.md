# 權限與審核補驗

2026-12-03 使用 `2629d021` 的 Java 21 Server、CLI 和 Web。固定的隔離環境使用 PostgreSQL 16、Redis、檔案儲存及掃描器，全部帳號、命名空間和套件均為合成資料。

| 變更 | 原候選已執行 | 本次補驗與待辦 |
|---|---|---|
| [已發布技能可見性](../2026-12-03-change-published-skill-visibility/tasks.md) | 真實 HTTP 縮小公開範圍後，匿名詳情拒絕且搜尋未列出技能。依次驗證擴大範圍期間保留私有、拒絕與撤回不放行、核准恢復公開。技能 ID 與同一發布版本 ID 保留。PostgreSQL 定向測試另驗陳舊索引、互斥、鎖及回滾。 | 管理清單翻頁、送審表單、跨空間 Suite 綁定，以及喪失成員資格後隱藏推廣來源均已補驗。 |
| [移除成員的既有所有者](../2026-12-03-clarify-skill-ownership-transfer/tasks.md) | 正常成員發布兩個版本。移除後，原所有者仍能讀取、下載舊固定版，Session 與具 `skill:manage` 的 PAT 改範圍均遭拒。普通外部帳號也無法讀取。停用後 Session／PAT 都無法下載。恢復帳號仍唯讀，重新加入後才可維護。管理員依原流程完成移除前的待審申請。 | [權限矩陣](../2026-12-03-clarify-skill-ownership-transfer/permission-matrix.md) 補上寫入口、Suite、CLI 和 Chromium。多人協作與交接仍由 [#732](https://github.com/iflytek/skillhub/issues/732) 和 [PR #797](https://github.com/iflytek/skillhub/pull/797) 跟蹤。 |
| 統一審核工作台 | Chromium 8 項使用真實 API，包括命名空間隊列與舊、新詳情入口、審核分頁、狀態篩選、Web 發布與駁回後重提。加入 GitHub 已發布來源及無來源技能的情境，OpenSpec strict 通過。GitHub 來源卡另有 7 項元件測試。 | 已補驗快照批次決定、返回狀態、跨空間資料隔離，以及人工 Preview。結果見下節。 |
| [簡介與概述](../2026-12-03-add-skill-presentation-fields/tasks.md)及[展示名稱](../2026-12-03-refine-display-name-publishing/tasks.md) | 真實審核詳情呈現待審摘要與有效概述，公開詳情仍顯示原版。核准後公開摘要更新，撤下新版本後讀回原名稱、摘要與版本。兩版下載的 `SKILL.md` 都與上傳檔逐位元組相同。 | 單欄與首次推廣的展示值、原始檔案已重驗。完整搜尋及後續推廣更新仍由原變更追蹤。 |

## 單欄提交重驗

在原候選重現只送摘要會使概述回退到包內文件。修正後，非空值是本次覆寫，省略欄位優先讀取新包中同欄位的明確 metadata，再繼承當前發布版的自訂值。空值或純空白明確使用新包預設。整組省略和 `resetPresentation=true` 沿用原規則。[規格](../2026-12-03-add-skill-presentation-fields/specs/skill-presentation/spec.md)

本次候選通過九種 Session／PAT multipart。審核詳情讀回本次有效值、繼承來源與發布前的公開隔離。比對核准版的原始 ZIP 檔案，撤下後讀回原摘要及固定版。Chromium 另實跑「恢復包內概述」並核對後端保存的摘要覆寫及概述預設。

2026-12-03（UTC+8）完成 PR #30 的單欄繼承及權限補驗交付。合併版 `07d5f6ca` 的 Server 與 Web 已在 Mac mini 部署並通過健康檢查。正式映像亦在隔離環境重驗上述九種提交及 Chromium 表單操作。[正式部署與結案](../2026-12-03-clarify-skill-ownership-transfer/deployment.md)

## 分頁、批次決定與人工 Preview

候選 `1fd23e91fd927bf764407fafd047b5c71ad3d750` 在隔離 Compose 裡使用 Java 21、PostgreSQL 16、Redis、檔案儲存及掃描器。候選 JAR 和 Web 靜態檔以 Git 內容建置，再封入隔離測試映像。所有帳號、包件與 GitHub 來源資訊皆為合成資料。待審單與掃描結論由實際系統產生，來源和快照關聯從隔離庫載入。

| 案例 | 驗證結果 |
|---|---|
| 已發布技能縮小／擴大可見性 | Chromium 開啟管理表單及工作台。即時縮小、送審、拒絕、撤回、掃描後核准均與 Session API 的兩頁投影一致。同一技能及版本保留，公開後固定版檔案與上傳雜湊相同。 |
| 管理投影的來源授權 | 推廣副本在移除成員後仍可匿名讀取。原有授權的來源與副本互鏈，移除成員後來源座標隱藏。 |
| 快照成員及跨頁選取 | 一個固定快照有 21 筆掃描通過的待審項目，分成 20 筆及 1 筆。跨頁選兩筆，開啟單筆詳情再返回，恢復成員頁碼及選取。回到快照隊列保留命名空間、來源關鍵字、待審狀態、請求類型及排序。 |
| 明確批次決定 | 只提交指定 ID。兩筆核准、一筆附理由拒絕，18 筆維持待審。空白理由不送出決定。第一次因合成資料缺少來源綁定而回滾，補登對應關聯後讀回三筆決定及其餘狀態。 |
| 跨空間及人工驗收 | 其他空間審核員無法取得快照，成員清單回空且 UI 無資料。指定無權命名空間的查詢遭拒。保留一筆掃描通過的待審供人工操作，Preview 只經本機回環連接共享。 |

Preview 更新至 `4ce6f87d` Web 後重新核對健康狀態、待審篩選與兩種審核帳號的資料邊界。2026-12-03 使用者回報人工驗收通過。隔離 Preview 隨後停止，已確認其容器已移除及本機入口無法連線。真實 GitHub 採集及遠端 CI 未在預覽驗收執行。

## 重驗入口

- `SkillVisibilityPostgresTest`、`SkillOwnerAccessPolicyTest`、`TokenCapabilityFlowIntegrationTest` 和 `JpaReviewQueueQueryRepositoryTest`。
- `web/e2e` 的 `namespace-review-detail-access`、`namespace-reviews-data`、`reviews-pagination`、`publish-flow-ui` 及 `rejected-version-republish`。
- 在隔離環境依序以維護者、審核員、普通外部帳號開啟同一固定版技能。從「我的技能」縮小範圍，再送出擴大申請。在「審核中心」核對原範圍、目標、掃描結論與有效展示欄位。最後重新查詢匿名搜尋、固定版與下載。
