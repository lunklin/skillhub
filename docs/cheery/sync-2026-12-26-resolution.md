# 2026-12-26 上游整批合併：衝突處理紀錄

分支 `sync/upstream-2026-12-26`。Fork `e9717e0a`＋上游 `25f9532a`，共同祖先 `c6911c6f`。決策見[上游跟進策略](./upstream-maintenance-decision.md#2026-12-26-整批合併)。

「保留兩邊」指兩邊的新增都留下。「Fork」「上游」指以該側為準。

## 權限與資料（審查重點）

| 檔案 | 處理 | 說明 |
| --- | --- | --- |
| `RouteSecurityPolicyRegistry`、`ApiTokenAuthenticationFilter`、`AuthContextFilter` | 保留兩邊 | 治理事件收件路由（Fork）與 SCIM 目錄路由（上游）都排除在瀏覽器與 Token 投影之外；管理端點投影依上游 |
| `ApiTokenScopeService` | 保留兩邊 | 治理 6 個 scope＋上游 `namespace:read`、`namespace:manage` |
| `SkillController` 讀取／下載 | 保留兩邊 | `skillVersionId`（Fork 固定版）優先，否則用 `skillId`（上游精確紀錄）；固定版下載沿用 principal 角色，一般下載用上游 `platformRoles` |
| `SkillPublishService` | 保留兩邊 | 主實作改為 `…, requestedSkillId, managedTokenId`；受管提交不取得自動發布資格；GitHub 來源自動發布依上游；展示欄位繼承沿用 Fork 的 `inheritPublishedPresentation`，補上上游的 overview 長度上限 |
| `SkillDeleteAppService` | Fork 架構＋上游檢查 | 保留 Fork 的 principal 版本與「僅擁有者／SUPER_ADMIN」；加入上游 API Token 刪除 TEAM 技能須仍是成員、負責人（移交後）可刪；新增 `deleteSkillByIdFromPortal` 別名 |
| `CliSkillAppService.deleteRemote` | 上游 | CLI 刪除改走 portal 檢查（較嚴） |
| `PromotionService` | 保留兩邊 | 受管命名空間拒絕替代路徑（Fork）＋上游 `namespaceAccessService.findRole` |
| `VisibilityChecker`、`SkillQueryService`、`SkillLifecycleProjectionService` | 保留兩邊 | 上游改為依負責人規則；Fork 的封存命名空間讀取檢查保留 |
| `SkillOwnerAccessPolicy`（無衝突，上游版本） | **待決策** | 上游：離開 TEAM 後原負責人不能讀內部內容。Fork REQ-OWN-02：保留唯讀。見下方 |

## 資料庫

上游 V128–V135 改為 `V135_1`–`V135_8`，內容與校驗值不變。對應測試：`LoginConnectionSecretMigrationTest`、`ScimGroupsMigrationTest`、`SkillOwnershipUpgradeTest`、`NamespaceTokenGrantMigrationTest`。`FlywayMigrationGuardrailTest` 改檢查主版號連號、135 子版號連號與 V10000 起的 Fork 區段。`managed-v132` 打包規則不變，仍會帶入 135 子版號。

## CLI、DSH 外掛、Web

| 範圍 | 處理 |
| --- | --- |
| CLI 登入 | 上游的已存憑證失效恢復流程＋Fork 的「不自動開瀏覽器、提示可能跳轉」 |
| CLI 請求 | 保留 Fork `fetchSafe`（封鎖未授權官方 Registry、跨範圍轉址不帶 Token） |
| CLI 發布 | Fork 預設 `private`＋上游 `--changelog`、`--skill-id` |
| CLI 指令 | `governance`（Fork）與 `discover`（上游）都保留 |
| DSH 外掛 | 上游 i18n、帳號與任務探索＋Fork 預設不連官方公開 Registry、需明確授權 |
| Web 路由 | 技能頁同時接受 `skillVersionId` 與 `skillId`；Suite 入口連結保留固定版 |
| Web 查詢錯誤 | 治理快取清除（Fork）＋上游「頁面自行處理 401/403」 |
| `schema.d.ts` | 暫時合併，**需在合併後的後端重新產生** |

## 合併後修正

- 上游目錄對帳的 `Receipt` 與 Fork 治理收件的 `Receipt` 在 OpenAPI 同名，改為 `DirectoryReceipt`，JSON 欄位不變。
- 其他同名型別（`RunSummary`、`Grant`、`Snapshot`、`Observation`、`Page`）需在執行中的後端核對 `/v3/api-docs`。

## 文件與規格

- 兩邊在同一天各自封存了同名的 `clarify-skill-ownership-transfer`，內容不同。Fork 的保留原路徑，上游的放在 `…-upstream`。
- `openspec/specs/skill-owner-membership-access/spec.md` 暫用上游版本（與目前程式碼一致），待決策。
- `enterprise-identity-r1b-org-create`：沿用 Fork 的封存位置，加入上游的 `verification.md`。

## 待決策

**移除成員後原擁有者能否唯讀自己的技能。** Fork 在 12/03 驗收的規則是可以唯讀、可下載舊版。上游改為不能，改由「移交」把責任交給留下的人。目前程式碼採上游；Preview 實測：移除後 Session 與 PAT 讀取、下載都回 403，管理員仍可。

決定前，`compose.cheery-security.yml` 固定 `SKILLHUB_OWNERSHIP_CONVERSION_ENABLED=false`，移除成員時不會自動清空 `owner_id`（上游 compose 預設會開）。移除時仍會登記待轉換項目，之後若打開，累積的登記會開始轉換。手動「移交」維持上游預設開啟。

若保留 Fork 規則，修改範圍（獨立審查確認）：

1. 讀寫分開：新增只供讀取的判斷，用於 `VisibilityChecker` 的 `canReadAsOwner`、`isDepartedOwner`、`readDenied`；`SkillOwnerAccessPolicy.isResponsible` 不動，否則刪除、發布、審核、可見範圍等寫入會一起放寬。
2. 我的技能：`ownerRetainsAccess`、`MySkillAppService`、`JpaMySkillQueryRepository`。
3. 成員移除時的轉換登記、`isRestricted` 限制與背景轉換，及已登記資料。
4. 治理資產目錄 SQL（`CatalogQueryRepository`）：目前只看 `owner_id`，不檢查成員、不認維護者與來源授權，需依決定統一。
5. 前端提示與四種語系文字；`skill-owner-membership-access` 與 REQ-DEP 規格；補回 Fork 回歸測試。

### 目前設定下的連帶影響（待同一次決定）

- **重新加入仍受限**：自動轉換關閉時，移除成員留下的轉換登記會停在 PENDING。原擁有者重新加入後仍不能更新該技能，「我的技能」也不會列出（上游測試 `pendingItemRestrictsTheRecordedUserEvenAfterRejoining`）。Fork REQ-OWN-04 原規定重新加入即恢復維護。
- **移交**：Fork 12/03 的 `clarify-skill-ownership-transfer/proposal.md` 寫明交接暫緩；合併後依上游預設開啟（`SKILLHUB_HANDOVER_ENABLED`）。完成移交會清空 `owner_id`、改由接收人維護；需接收人同意，有稽核。移交與背景轉換尚無受管空間檢查。
- **接管**：上游規格說擁有者離隊時空間 OWNER 可接管，但程式只在擁有者停用且仍是成員時可用。
- 合起來：決定前，離隊者的技能不能轉換、不能接管，原擁有者重新加入也不能更新，沒有人能以負責人身分更新這些技能（管理員權限不受影響）。
- 手動「離隊技能轉換」已收緊並受同一開關控制；打開前需補空間 ACTIVE 檢查。

## 權限變動（請負責人知情）

- `DELETE /api/v1/skills/id/{id}`：Fork 限 `SUPER_ADMIN`，合併後與上游相同，擁有者或負責人也可呼叫（仍檢查擁有者、寫入權與 Token scope）。
- CLI 刪除改走 portal 路徑：API Token 多了「須仍是成員」（較嚴）；具 `SKILL_ADMIN` 的擁有者不再經 `assertCanWrite`（較寬）；同名多筆時刪呼叫者自己的那筆（Fork 原本回「未刪除」）。

## 外連（未由 overlay 固定）

- 頭像審核 `skillhub.avatar.moderation.provider`：合併前就有，未設定時不送出；正式環境若已設定，維持原狀，未在 overlay 覆蓋。
- 密碼重設信走 `SPRING_MAIL_*`；組織網域驗證由管理員操作時查外部 DNS。
