各波的提交、驗收證據及 Issue 關閉條件見[驗收紀錄](./verification/issue-acceptance.md)。

## 1. W1／G1.5 — 契約與前置證據（T00、T01）

- [x] 1.1 T00 確認產品基線、現有實作與部署差異、認證／ACL、可觀測粒度、工具及資源。交付固定基線、已知偏差與未知項；部署或工具可用須各有證據。
- [x] 1.2 T01 覆核 proposal／design／五項 delta／tasks、v1 欄位與錯誤、角色和 edge 矩陣、雙向追溯及公開資料檢查。保留 strict validation、status、apply context 結果。由非作者 GPT reviewer 獨立覆核固定文件內容，主控整合結論。
- [x] 1.3 T01 觀測預檢（W1-B，T01d）。經核准的合成試點需有固定版本、可信步驟起訖（含取消限制）、來源與主體可配對；另一端查核工具版本／欄位／限制。分列只讀、安裝、模型自述、錯版及取消。缺可信邊界或授權即阻塞；此證據只供 G1.5。
- [x] 1.4 T01 隔離預檢（W1-C，T01e）。核對兩套配置、project／network／volume／DB、loopback 埠及 API URL，各寫獨立合成 marker，證明不能交叉讀寫，關一套不影響另一套及既有服務。資源不足時由主控核准串行，仍須維持對既有環境的實測隔離。
- [x] 1.5 主控整合三項 W1 證據與未決事項，經 G1.5 人工決策、契約及下一包授權後才可進 W2。後續每包固定父 SHA、分支、worktree、可寫範圍及資源；須有經授權的費用與運算配置。

## 2. W2 — 資產目錄與收件（T02、T04）

- [x] 2.1 T02 依 T01 的 AssetRef／VersionRef／ACL 實作原生唯一映射及可重跑投影、外部登錄與來源健康。提供 A01–03。驗 AC01、AC05，及 AC06、AC16、AC18 的目錄部分。
- [x] 2.2 T04 依 T01 契約隔離實作 source policy、專用憑證、入站與去重、亂序投影、品質與健康及停用交易。以合成 contract fixture 驗證，不授真資產權。驗 AC07、AC09–11、AC13–14、AC17、AC19 的服務部分，並供 AC12 收據對帳。

T02、T04 僅在 G1.5 後可獨立並行，共用凍結契約。整合須核對權威版本與 ACL，接線失敗先關對應新功能。

## 3. W3 — 關係與管理頁（T03、T06）

- [x] 3.1 T03 在 T02 驗收後擴充版級邊、Workflow／Contract、版本生命週期、稽核與影響查詢，交付 A04–07。驗 AC02–04、AC06，保留舊核准指標的失敗交易斷言。
- [x] 3.2 T06 在 T02、T04 均驗收後完成 B01–06、A08 互查、受權指標、L2 回饋與來源管理 UI，消費 T04 API；驗 AC09–10、AC13、AC15–17。A08 路由及共享契約由整合者按序接入。

W3 已以 `a4ad2fe8` 完成同版本機驗證及產品驗收，詳見[W3 驗收結果](./verification/issue-acceptance.md#w3-驗收結果)。

## 4. W4 — 介接與真實受控試點（T05）

- [x] 4.1 T05 在 T03、T04 驗收後整合 REST／OpenAPI、CLI JSON、唯讀 MCP，核對新舊命令；驗 AC07、AC13、AC16、AC18 的客戶端部分。
- [x] 4.2 T05 在明確環境、資料及試跑授權下實作受控 wrapper、耐久 outbox；以治理 REST 執行一端真實合成試點並交付另一端相容證據。驗 AC03 的舊 Run 固定版本、AC08、AC11–12、AC14、AC19。送達不明先逐筆對帳；缺真實可採信觀測即阻塞。

T05 兩項工作已完成隔離環境本機驗收，並納入 T07 固定版本整合驗收。[W4 驗收紀錄](./verification/t05/README.md)

## 5. W5 — 隔離整合、相容與交付（T07）

- [x] 5.1 T07 在 T03、T05、T06 驗收後固定候選 SHA，按下表執行 AC01–20，保留 CI、原 Registry 回歸、安全負例、兩頁 E2E 與產品操作證據。
- [x] 5.2 T07 在隔離舊資料副本演練升級、重跑投影、備份還原、保留與刪除及舊應用實際讀寫。記錄 Flyway、舊映像 digest、兼容及可還原限制。
- [x] 5.3 由非作者獨立審查同一候選，產品負責人完成隔離 Preview 人驗並授權後才申請合併／發布。正式採集、部署及還原依各自權限核定。

T07 於 2026-12-02 結案。AC01–20 全數通過，GitHub Checks 未回報時依產品負責人對 PR #25 的核准採用本機證據。已讀回 `main` 合併提交 `3f73ccd7` 及 Mac mini 正式部署。[W5 驗收矩陣](./verification/w5-acceptance.md) · [結案與部署紀錄](./verification/issue-acceptance.md#w5t07-結案)

共享 route policy、router／i18n、共用 DTO／OpenAPI 和 Flyway 次序由整合者單一寫入。分包保留候選與父 SHA、操作範圍、合成輸入、預期、實際、命令、requestId／收據及回歸狀態；失敗保留證據，結果不明先讀回，越權與隔離失敗交主控。後端採 `make test-backend-app`（含依賴模組）；共享修改追加 `make test-backend`，交易與遷移用實際 PostgreSQL。Web 跑 `make typecheck-web lint-web test-frontend build-frontend` 與隔離真實 E2E；CLI 跑 `make lint-cli typecheck-cli test-cli build-cli`。OpenAPI 由隔離環境的本候選生成，不手修生成型別；先核對 schema 漂移及 staging 腳本會啟停哪些服務，再決定是否執行。W1 文件規格檢查與所有產品驗收分開記錄。

## 追溯與驗收

每個 AC 對應唯一命名場景。Spec 用 AC 反查本表的驗收方法與責任包。各責任包先提供分項證據，AC01–20 的整合驗收仍由 T07 在固定候選進行。

固定候選的逐項驗收結果與覆蓋限制見 [W5／T07 整合驗收矩陣](./verification/w5-acceptance.md)。

| AC | 命名場景 | 驗收方法及最低證據 | 主責包（T07 整合） |
|---|---|---|---|
| AC01 | [八類資產及同座標無重複](./specs/governed-asset-catalog/spec.md) | 隔離原生資料加入合成各類型、兩 Skill owner 和同座標 Suite；重跑 backfill，比對各 API ID、數量與權威 | T02 |
| AC02 | [兩個 Workflow 共享子 Skill](./specs/versioned-asset-relations/spec.md) | 建兩 Workflow、單固定子版本，讀正反向關係及清單；對照角色、版本、唯一資產 | T03 |
| AC03 | [升版、改名與刪除後的歷史](./specs/versioned-asset-relations/spec.md) | 固定邊及舊 Run 後升版、改名，演練權威原生刪除；查候選、舊快照／Run 與有權 tombstone | T03、T05 |
| AC04 | [拒絕無權、無效、競爭成環與隱藏中介](./specs/versioned-asset-relations/spec.md) | 真 PostgreSQL 兩連線有控制地競爭核准；加跨 namespace、不可見與失效 fixture；核拒絕、不可推知中介及指標不變 | T03 |
| AC05 | [漂移、失效及未驗無法靜默核准](./specs/governed-asset-catalog/spec.md) | 注入固定 revision 健康 fixture，依次漂移、失效、未驗；查健康、核准指標、採用拒絕及無抓取 | T02 |
| AC06 | [新治理生命週期及原生發布並行](./specs/governed-asset-catalog/spec.md) | 以維護、審核及無權三身分執行狀態轉移，讀指標、歷史、成功稽核及原生發布斷言 | T02、T03 |
| AC07 | [取得包、閱讀或草稿未執行](./specs/governance-clients/spec.md) | 逐一做下載、安裝、讀取、草稿、自述，對照前後 ledger、目錄統計、Run 指標 | T04、T05 |
| AC08 | [真實外部 Agent 與另一端相容證據](./specs/governance-clients/spec.md) | 一端實跑可信固定步驟；保留 runtime／adapter 版本、指紋、起訖、principal、回執與 Run 讀回；另端版本化相容表與正反例 | T05 |
| AC09 | [有證據的根與子只計一次工作](./specs/governance-run-feedback/spec.md) | 重播無證據、根、可驗子和隱藏根 fixture；對照根數、固定版本數與身份可見結果 | T04、T06 |
| AC10 | [成功率、取消與未知分開](./specs/governance-run-feedback/spec.md) | 手算期間及 ACL 固定資料的桶與成功率，查 UTC 邊界、終結衝突及零分母；核 UI 與 REST 一致 | T04、T06 |
| AC11 | [競爭重送、終結先到與兩種衝突](./specs/governance-run-ingest/spec.md) | 真 PostgreSQL 同鍵競爭、序號衝突、終結先到和終結雙聲明；對照 ledger、同 receipt、原始與重建投影 | T04 |
| AC12 | [斷線、重啟與回執遺失](./specs/governance-clients/spec.md) | 控制網路斷開、丟回應及重啟，檢查 outbox、逐筆收據和容量／TTL 可見失敗 | T05 |
| AC13 | [無效憑證、偽造身分與跨界](./specs/governance-run-ingest/spec.md) | 真認證鏈測撤銷、舊 scope、偽造 actor、跨 scope／registry／namespace、隱藏圖與僅彙總角色；比對拒絕及無收據／資料洩漏 | T04、T05、T06 |
| AC14 | [秘密、超限與出站邊界](./specs/governance-run-ingest/spec.md) | 植入合成秘密及超限 payload；觀察 DB、outbox、log、安全回應、核准 TLS 與目的地封鎖 | T04、T05 |
| AC15 | [脫敏回饋沿舊版本來回查閱](./specs/governance-run-feedback/spec.md) | 受權瀏覽器操作兩頁及 L2 回饋，重讀舊版／Run、負責人和狀態，檢查無權／非 L2／無知識交接 | T06 |
| AC16 | [四端同主體查詢一致](./specs/governance-clients/spec.md) | 同 principal 以真實 Web/API/CLI/MCP 讀多頁與精確版、依賴、影響及拒權；比對資料與安全錯誤 | T02、T05、T06 |
| AC17 | [未接入與未知涵蓋率](./specs/governance-run-feedback/spec.md) | 構造未接入、缺分母、離線客戶端、已接入但無事件；核來源品質狀態及 null／空值 UI | T04、T06 |
| AC18 | [原 Registry 端到端回歸](./specs/governance-clients/spec.md) | 隔離升級前後測原搜尋、精確版本、發布／掃描、下載、Suite／bundle 安裝、舊 CLI 及原稽核 | T07 |
| AC19 | [撤銷或關旗後停止新收件](./specs/governance-run-ingest/spec.md) | 控制停用／撤銷競爭及客戶端排隊；觀察提交、收據、網路目的地及 Registry／舊 CLI 實跑 | T04、T05 |
| AC20 | [兩頁操作、隔離遷移及回退](./specs/governance-clients/spec.md) | 真實 E2E ＋人工操作，隔離備份還原與舊映像驗證，對照資料、Flyway、版本 digest、候選 SHA 及不相容限制 | T07 |

| PRD | 規格責任及逆向查核 | AC／責任包 |
|---|---|---|
| A01 | governed-asset-catalog · 分類、受權總覽 | AC01 · T02 |
| A02 | governed-asset-catalog · 清單、搜尋與篩選；governance-clients · 共用契約 | AC01、AC16 · T02、T05 |
| A03 | governed-asset-catalog · 登錄、詳情與權威來源；governance-clients · 版本讀取 | AC01、AC05、AC06、AC16 · T02、T03、T05 |
| A04 | versioned-asset-relations · 版本級關係；governance-clients · 介接 | AC02、AC04、AC16 · T03、T05 |
| A05 | versioned-asset-relations · Workflow／Contract 與驗圖 | AC02、AC04 · T03 |
| A06 | governed-asset-catalog · 核准；versioned-asset-relations · 版本差異 | AC03、AC04、AC05、AC06 · T02、T03、T05 |
| A07 | versioned-asset-relations · 候選影響；governance-clients · 影響查詢 | AC03、AC04、AC16 · T03、T05 |
| A08 | governance-run-feedback · 頁 A 預填並互查 | AC15、AC20 · T06、T07 |
| B01 | governance-run-feedback · 受權指標；governance-clients · 可信執行 | AC07、AC08、AC09、AC10、AC17 · T04、T05、T06 |
| B02 | governance-run-feedback · 分頁與篩選；governance-clients · 共用權限 | AC09、AC10、AC13、AC16、AC17 · T04、T05、T06 |
| B03 | governance-run-feedback · 時間線與回饋；governance-run-ingest · 投影；governance-clients · 可信執行 | AC03、AC08、AC09、AC11、AC15 · T04、T05、T06 |
| B04 | governance-run-feedback · L2 基本回饋、負責人及處理狀態 | AC14、AC15 · T04、T05、T06 |
| B05 | governance-run-ingest · 來源、收據、停用；governance-clients · outbox | AC11、AC12、AC13、AC14、AC17、AC19 · T04、T05、T06 |
| B06 | governance-run-feedback · Run 回查精確版本；versioned-asset-relations · 歷史 | AC03、AC15、AC20 · T03、T05、T06、T07 |

| 決策 | 工程著落 | AC／責任包 |
|---|---|---|
| D01 | governed-asset-catalog、versioned-asset-relations 的企業治理 | AC01–06 · T02、T03 |
| D02 | governed-asset-catalog 的單權威及外部 revision | AC01、AC05、AC06 · T02、T03 |
| D03 | governance-clients、governance-run-ingest 的共用 REST、CLI、MCP、入站 | AC08、AC11–14、AC16 · T04、T05 |
| D04 | governed-asset-catalog、versioned-asset-relations 的分型治理與相容 | AC01–06、AC18 · T02、T03、T07 |
| D05 | governance-clients 的外部執行、governed-asset-catalog 的外部知識、governance-run-feedback 的 L2 | AC01、AC07–09、AC14、AC15 · T02、T04、T05、T06 |
| D06 | proposal 的 Phase 1 邊界與 T07 隔離交付 | AC01–20 · T00–07 |
| D07 | A01–08、B01–06、governance-run-feedback 的根子及互跳 | AC09、AC10、AC15、AC17、AC20 · T04、T06、T07 |
