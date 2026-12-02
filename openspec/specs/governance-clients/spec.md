# governance-clients Specification

## Purpose
定義 Web、REST、CLI 與唯讀 MCP 的共用治理介面、受控執行回報及既有 Registry 相容性。

## Requirements

### Requirement: 共用 REST 契約與受權客戶端（A02、A03、A04、A07、B02）

系統 SHALL 透過內部 REST 提供治理查詢及授權寫入，並由 OpenAPI 記錄穩定版本識別、scope、欄位和錯誤。CLI SHALL 提供最小機讀治理查詢，使用既有逐 registry 認證。MCP SHALL 提供以呼叫者身分執行的本地 stdio 唯讀資產、精確版本、依賴及影響工具。Web、REST、CLI 和 MCP SHALL 經相同服務執行業務驗證。

#### Scenario: AC16 — 四端同主體查詢一致

- **WHEN** 同一 principal、授權及查詢條件從 Web、REST、CLI JSON 與 MCP 讀一個舊版本及其關係，再查不可見固定版本
- **THEN** 受權資料的穩定識別、版本、關係和分頁結果一致，四端均拒絕越權且不透露存在性；CLI 診斷不混入 stdout JSON，MCP 無寫入或代理工具能力

### Requirement: 只從可信執行邊界回報（B01、B03）

受控 wrapper SHALL 在外部步驟開始前固定版本及指紋或 revision，從執行者無法偽造的步驟邊界取得關聯識別、起訖與結果分類。系統 SHALL 區分 `runtime_observed`、`adapter_reported`、`self_reported`，根證據不得外推子執行。

#### Scenario: AC07 — 取得包、閱讀或草稿未執行

- **WHEN** 只下載、安裝、解析、讀取文件、插入草稿或由模型聲稱已完成
- **THEN** 不生成可信開始／終結，工作數、單資產 Run 數及成功率分子分母均不增

#### Scenario: AC08 — 真實外部 Agent 與另一端相容證據

- **WHEN** 至少一端真實受控外部 Agent 執行固定版本的合成分類步驟，另一端用明確工具版本查核欄位、事件及可觀測限制
- **THEN** 真實步驟起訖、版本、來源及服務端主體可與治理 REST 的逐筆收據及 Run 詳情對帳；另一端留下相容記錄；錯版本、草稿、純進程退出及取消不產生虛假成功

### Requirement: 有界持久補送與私有目的地（B05）

Wrapper SHALL 僅把通過最小資料驗證的事件保存於受權本地耐久 outbox，並僅送明確核准的內部 TLS 目的地。補送 SHALL 保存事件身分，遵守容量及 TTL，透過逐筆耐久收據清除已確認項。永久拒收、隊滿或到期 SHALL 可見；停用或撤銷後停止傳送。

#### Scenario: AC12 — 斷線、重啟與回執遺失

- **WHEN** 網路中斷後重新啟動客戶端，恢復時其中一個事件的 commit 回應曾遺失，再測隊滿與過期
- **THEN** 有界補送使用原事件 ID 與序號，逐筆核對收據後只清該筆，服務端無重複，未能補送有可見分類，不轉送其他目的地

### Requirement: 原 Registry 相容與隔離交付

Phase 1 SHALL 維持原生搜尋、精確版本、發布、掃描、下載、Suite 安裝及舊 CLI 的原有行為，並 SHALL 以隔離 Preview、真實操作、升級與還原證據驗收。

#### Scenario: AC18 — 原 Registry 端到端回歸

- **WHEN** 在隔離舊資料升級環境執行既有搜尋、精確讀取、發布／掃描、下載、Suite／bundle 安裝和舊 CLI
- **THEN** 原有權限、相容輸出、掃描與稽核語義可驗證，新增接入關閉時仍可用

#### Scenario: AC20 — 兩頁操作、隔離遷移及回退

- **WHEN** 同一固定候選完成兩管理頁操作、真實 E2E、舊庫升級、備份還原及舊應用相容性演練
- **THEN** 有可重查的候選、資料、舊映像及 Flyway 證據；若舊應用拒絕新 schema，記錄不可只退映像並以隔離備份復原舊讀寫；正式資料無變更
