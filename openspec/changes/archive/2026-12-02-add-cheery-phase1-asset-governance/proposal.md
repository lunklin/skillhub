## Why

企業需要從 SkillHub 查詢各類 AI 資產的權威來源、責任人、核准版本與影響範圍，也需要知道有哪些外部執行具備可驗證的版本與結果證據。現有 Registry 與 Suite 保存及分發固定版本，下載、安裝、草稿驗證和網站分析各有既定用途；真實執行另由受控來源報送。

依據 [Phase 1 PRD v1.0](../../../../docs/prds/cheery-ai-asset-governance-phase1-v1.0-prd.md)、[路線圖與決策](../../../../docs/prds/cheery-ai-asset-governance-roadmap.md)及 G1 rc2.1。產品文件已由 PR #10 合併，Refs #7，固定本次檢出 `2f908c6657b7b0d5de0ab44028ebe3e80184c341`。PRD 中描述原文件待審的文字保留作為文件歷史。

## What Changes

- 採混合治理，依資產類型複用原生記錄或登錄外部不可變版本，提供頁 A 的目錄、核准、版本關係及影響查詢（D01、D02、D04、D07）。
- 以版本化、僅限內部的入站事件保存可驗證的外部 Run，提供頁 B 的受權指標、來源健康、基本回饋及歷史互查（D05、D07）。
- 以 REST 共用授權，提供機讀 CLI、唯讀本地 MCP 及受控 wrapper（D03）。分發和原有 CLI 照既有契約服務。
- 本次範圍為 Phase 1（D06）。外部 Runtime 執行工作，外部知識平台治理知識。成果評測、知識入庫、出站訂閱、自由對話全量涵蓋及跨部門效益治理屬後續決策。

## Capabilities

### New Capabilities

- `governed-asset-catalog`：統一目錄、混合治理、健康及核准生命週期。
- `versioned-asset-relations`：固定版本關係、Workflow／Contract、並發核准與受權影響。
- `governance-run-ingest`：來源授權、最小事件、耐久收據、可重播投影與停用。
- `governance-clients`：共用介接、受控執行觀測、持久補送及 Registry 相容。
- `governance-run-feedback`：受權指標、Run 詳情、基本回饋與兩頁互查。

### Modified Capabilities

無。原有 Registry、Suite、身分、掃描和分發能力透過原有權威契約接入。

## Impact

影響 Java app/domain/infra/auth、PostgreSQL/Flyway、Web 管理頁、OpenAPI、CLI 及薄 MCP／wrapper。隔離預覽及相容回歸涵蓋既有 Registry。詳細 A01–08、B01–06、D01–07、AC01–20 與 T00–07 對應見 [tasks.md](./tasks.md)。

本 Change 最初供 G1.5 審查。當時需核對 W1 規格、合成觀測預檢與隔離預檢，經主控及產品負責人確認後，方可依另行授權進入 W2。後續產品驗收進度見[驗收與結案紀錄](verification/issue-acceptance.md)。

W1 工程追蹤：[Issue #11](https://github.com/lunklin/skillhub/issues/11)。[G1.5 試驗記錄、證據與重現方法](verification/README.md) 與規範分開；試驗結果不能替代未實作的產品驗收。
