# CHEERY SkillHub 上游跟進策略

- 2026-12-26 負責人改為**一次整批合併上游**（`iflytek/skillhub` `25f9532a`），在分支 `sync/upstream-2026-12-26` 合併、驗證，經本人驗收後才併入 `main`。此次合併以下方「2026-12-26 整批合併」為準；之後是否回到按需同步，另行決策。
- 原核定 **A｜按需同步**。查核及決策日期為 2026-12-05。[負責人在 Issue #58 的決策](https://github.com/lunklin/skillhub/issues/58#issuecomment-7439805716)

保留 [Issue #3](https://github.com/lunklin/skillhub/issues/3) 承諾的上游同步能力，以逐案評估、選擇性移植的方式履行。優先評估安全修補，每次另開 Issue，記錄來源提交及相依變更，評估 Git 衝突、驗證授權回歸和遷移相容性，經負責人批准才移植。整批合併上游在策略範圍外。私有 Registry、本地掃描和稽核的安全基線繼續適用。

## 查核結果

| 2026-12-05 遠端 `main` | 基準提交 | 僅此方可達的提交 | 預設 Flyway 遷移 |
| --- | --- | ---: | --- |
| `iflytek/skillhub` 上游 | [`96e491b2748e4d8556a8b6306f48b4a777cad985`](https://github.com/iflytek/skillhub/commit/96e491b2748e4d8556a8b6306f48b4a777cad985) | 232 | V1–V140 |
| `lunklin/skillhub` Fork | [`fd296ac62c618b69f8c61eb17ed06a6bcd3564e1`](https://github.com/lunklin/skillhub/commit/fd296ac62c618b69f8c61eb17ed06a6bcd3564e1) | 146 | V1–V135 |

共同祖先為 [`c6911c6f79b09598bb44089301c406664a32f76d`](https://github.com/iflytek/skillhub/commit/c6911c6f79b09598bb44089301c406664a32f76d)。在暫存 bare repo 用 Git 2.54.0 以 Fork 為第一側執行 `merge-tree`，得到 **52 個不同的衝突路徑**，涵蓋 API Token 驗證與權限範圍、發布／刪除、CLI 與 DSH 外掛、配置及生成的 API 型別。這個數字衡量兩個提交做整批合併時的 Git 衝突。選擇性移植的成本須看個別變更及其依賴。[Git `merge-tree` 輸出說明](https://git-scm.com/docs/git-merge-tree)

交付前以 Fork [`f82c1a07d1a471caf01897f25d8aa37cc4c14ab4`](https://github.com/lunklin/skillhub/commit/f82c1a07d1a471caf01897f25d8aa37cc4c14ab4) 與同一上游提交重跑。Fork 獨有提交增至 **148**，上游仍為 **232**。Fork 相較初查的檔案差異只有 `docs/cheery/security-overlay.md`，衝突仍是 52 個路徑，遷移版號對照一致。

兩邊在 `server/skillhub-app/src/main/resources/db/migration` 的 V1–V127 檔名和 Git blob 相同。以下八個版號的檔名與內容均不同。因為檔名本身不同，Git 能同時收下兩份檔案，這八組碰撞要另用 Flyway 版號查核。

| 版號 | CHEERY Fork | 上游 |
| --- | --- | --- |
| V128 | 資產目錄 | 登入連線密鑰版本 |
| V129 | 治理執行紀錄匯入 | Namespace Token 明確授權 |
| V130 | 來源目錄存取控制 | SCIM 使用者 |
| V131 | 來源指派與觀測 | Skill 所有權欄位 |
| V132 | 資產版本關係 | Skill 移交請求 |
| V133 | 治理執行紀錄讀取與回饋 | 申請的所有權修訂 |
| V134 | 已刪除 Skill 的治理歷史 | Skill 所有權轉換 |
| V135 | 受管 Skill 提交標記 | 關閉已完成的所有權轉換 |

另有一條既有的 Fork `managed-v132` 升級路徑，保留另一份已發行的 V132，使用 `132.1` 補資產關係，再接共用遷移。上述範圍是預設路徑的檔案盤點。兩種既有歷史都需納入任何未來 schema 相容性驗證。本次查核只讀 Git 與檔案，資料庫行為未執行驗證。[Fork 遷移樹](https://github.com/lunklin/skillhub/tree/fd296ac62c618b69f8c61eb17ed06a6bcd3564e1/server/skillhub-app/src/main/resources/db) · [上游遷移樹](https://github.com/iflytek/skillhub/tree/96e491b2748e4d8556a8b6306f48b4a777cad985/server/skillhub-app/src/main/resources/db/migration) · [受管 V132 升級說明](../managed-skill-submission.md#upgrade-a-database-with-the-managed-v132-migration)

## 選項與對 #3 的影響

[Issue #3](https://github.com/lunklin/skillhub/issues/3) 承諾保留後續上游同步能力，並維持私有 Registry、本地掃描與稽核的安全基線。以下選擇調整的是同步承諾，三個選項都延續這些安全要求。

| 選項 | 維護成本與風險 | 對 #3 同步承諾的影響 |
| --- | --- | --- |
| **A｜按需同步（已核定）** | 由負責人按需求批准選擇性引入。可沿用上游成果，每次需盤點相依提交、驗證授權及私有 Registry 回歸，涉及 schema 時須解決遷移順序與歷史相容性。新遷移分段還需配套調整現有測試。 | 維持選擇性同步能力，以個別 Issue 批准與驗證。 |
| **B｜獨立維護** | 新功能依 CHEERY 路線圖演進，減少為跟上游維持可合併性所需的工作。CHEERY 要持續追蹤上游與依賴的安全公告、受支援版本及相容性，對適用修補開獨立 Issue、安排驗證與發布。缺少維護責任人時，修補延誤是主要風險。 | 若採用 B，須以 #58 的明確批准取代 #3 的同步承諾。保留來源可追溯性，未來如需借用個別修補，按 Issue 單獨評估與授權。 |
| **C｜只維運** | 停止新增產品功能，資源集中在服務穩定、安全修補及必要升級。日常功能開發投入最低，仍要維護相依套件與部署，遇到上游停止支援時需決定升級路線或退場。 | 將 #3 的同步承諾收斂至經批准的維運需求，並另外處理 CHEERY 路線圖的暫緩或終止。 |

查核階段曾建議 B，主要考量是 CHEERY 已有獨立的 Phase 1 產品路線，以及維持遷移相容性的成本。負責人選定 A，以逐案評估的成本保留引入上游修補的能力，同時維持既有產品路線。[CHEERY 資產治理路線圖](../prds/cheery-ai-asset-governance-roadmap.md)

## Fork 新增遷移的版號規則

- 為 Fork 後續新增的版本化 SQL 遷移保留 **V10000–V19999**。上游基準已用 V1–V140，Fork 預設已用 V1–V135。首支使用 `V10000__描述.sql`，之後取已分配最大值加一。開 PR 與合併前重查 Fork `main`、在途遷移 PR 及上游已用版號。遇到重號、上游進入區段或區段用完時，先重新決策。這是 Fork 的保留約定。
- 現行測試 `versionedMigrations_mustRemainContiguous` 要求預設路徑從 V1 起連號，直接新增 V10000 會失敗。**首次在新區段新增遷移時，同一個 PR 必須調整該連號測試**，保留舊區段和版號唯一性檢查，並驗證新區段從 V10000 起連號。該 PR 也須用隔離環境驗證全新安裝、標準升級及 `managed-v132` 升級。[遷移測試](../../server/skillhub-app/src/test/java/com/iflytek/skillhub/db/FlywayMigrationGuardrailTest.java) · [受管路徑打包設定](../../server/skillhub-app/pom.xml)
- V128–V135 的既有碰撞仍需另案處理。當資料庫已套用較高的 Fork 版號，較低版號的上游遷移也可能被 Flyway 略過或造成驗證問題。任何後續引入應設計與驗證向前升級路徑，保留已發行腳本及校驗值。[Flyway Out of Order 預設](https://documentation.red-gate.com/fd/flyway-out-of-order-setting-277579015.html) · [Flyway 校驗](https://documentation.red-gate.com/flyway/reference/commands/validate)

## Agent 規則與本次交付

[`AGENTS.md`](../../AGENTS.md) 檔尾的 CHEERY 區塊記錄按需同步、未結案 OpenSpec 的授權門檻和新遷移版號規則。通知郵件、DSH 外掛及企業身分等未結案的上游變更，均須經負責人另行授權才接手。

此次交付限決策及 Agent 規則。上游同步、修補移植、測試修改、既有遷移檔、正式資料庫與部署均在範圍外。

## 重現查核

以下命令只向新建的暫存 bare repo 取回固定提交，不使用專案工作樹。`merge-tree` 回傳 `1` 表示模擬結果有衝突，後續只統計輸出的衝突路徑。

```sh
audit_repo=$(mktemp -d)
git -C "$audit_repo" init --bare --quiet
fork=fd296ac62c618b69f8c61eb17ed06a6bcd3564e1
upstream=96e491b2748e4d8556a8b6306f48b4a777cad985
git -C "$audit_repo" fetch --no-tags https://github.com/lunklin/skillhub.git "$fork"
git -C "$audit_repo" fetch --no-tags https://github.com/iflytek/skillhub.git "$upstream"
git -C "$audit_repo" merge-base --all "$fork" "$upstream"
git -C "$audit_repo" rev-list --left-right --count "$upstream...$fork"
merge_status=0
git -C "$audit_repo" merge-tree --write-tree --name-only -z "$fork" "$upstream" > "$audit_repo/merge-tree.out" || merge_status=$?
test "$merge_status" -eq 1 || exit 1
python3 - "$audit_repo/merge-tree.out" <<'PY'
import sys
from pathlib import Path

fields = Path(sys.argv[1]).read_bytes().split(b"\0\0", 1)[0].split(b"\0")
paths = sorted(set(fields[1:]))
print(len(paths))
for path in paths:
    print(path.decode())
PY
git -C "$audit_repo" diff --no-renames --name-status "$fork" "$upstream" -- server/skillhub-app/src/main/resources/db/migration
```

## 2026-12-26 整批合併

- 範圍：Fork `e9717e0a` 與上游 `25f9532a`，共同祖先 `c6911c6f`。Fork 獨有 164 個提交，上游 420 個。`merge-tree` 共 70 個衝突檔案。
- 遷移編號：上游 V128–V135 與 Fork 已發行的 V128–V135 撞號。Fork 腳本及校驗值不動，上游八支改為 `V135_1`–`V135_8`（Flyway 版號 135.1–135.8），順序不變；上游 V136 起照原號。已套用 Fork V135 的資料庫會依序套用 135.1 起的腳本。`FlywayMigrationGuardrailTest` 改為檢查主版號連號、135 子版號連號與 V10000 起的 Fork 區段。
- Fork 新遷移仍使用 V10000–V19999。之後跟進上游時，上游原 V128–V135 已在本 Fork 改名，Git 會顯示改名；V160 起的新上游腳本不受影響。
- 外連：上游新增的模型連線、任務探索、企業登入、目錄同步與前端分析，均由 `compose.cheery-security.yml` 固定關閉。
- 已知產品規則衝突：Fork 的「移除成員後原所有者保留唯讀」（REQ-OWN-02）與上游「離開 TEAM 後原負責人不能讀內部內容，改用移交」相反。合併後程式碼採上游規則，待負責人決定。兩邊的 OpenSpec 分別保存在 `archive/2026-12-03-clarify-skill-ownership-transfer` 與 `…-upstream`。
