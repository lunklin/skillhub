## Context

Phase 1 PRD v1.0、路線圖 D01–D07 與 G1 rc2.1 為需求與設計輸入。此處定義待 G1.5 覆核的 v1 工程契約。現有實作只作相容基線。

| 既有來源 | 複用與差額 |
|---|---|
| `ResourceDiscoveryController`、Flyway V13、`SkillController` | 合併搜尋及 Skill 座標照舊；V13 允許同座標的不同 Skill owner，治理唯一鍵使用權威主鍵 |
| `SkillSuiteController`、`SkillSuiteVersionMember`、`SkillSuiteReferenceQueryRepository` | 成員、入口、下載及安裝仍由原生 Suite 決定；既有反查只含最新已發布版本，治理補精確歷史版本的受權投影 |
| `OrganizationAuthorizationService`、`NamespaceAccessPolicy`、`RouteSecurityPolicyRegistry`、`ApiTokenScopeService`、`AuditLogService` | 複用現有身分、ACL、雜湊和稽核邊界；明列新治理能力，組織授權須映射到明確 namespace 範圍 |
| Runtime Integration、Flyway V69、`SkillRatingController` | 已有解析／合規、草稿驗證和公開評分；執行收件及 L2 回饋各有自己的資料及 ACL |
| `add-skill-suites`、`add-suite-bundle-publishing`、`enterprise-identity-platform`、`split-api-token-skill-capabilities` | 保留原契約；Knowledge package 提案也不改寫，本期 Knowledge 為外部引用 |
| OTLP business logs、前端 analytics | 保有既定統計用途；可靠收件、Run 回饋與治理稽核使用內部資料路徑 |

## Goals / Non-Goals

- 提供資產管理和執行回饋兩個入口，統一固定版本、權限、影響、來源與基本真實執行資料。
- 以單一 Java 服務的 app/domain/infra/auth 邊界接入既有 Registry。外部 Runtime 持有原始輸出並執行，外部 Knowledge 持有原文。
- Phase 1 僅內部入站事件、基本回饋及兩頁；出站訂閱、完整成果審核、知識入庫、全量監控與跨組織成效屬後續範圍。

## Decisions

### 1. 權威、識別與版本狀態

Controller 做傳輸與可信身分，app 開交易與協調權威查詢，domain 驗不變量，infra 實作 domain repository，app query repository 組裝跨域讀模型。關係用 PostgreSQL；既有搜尋與儲存抽象照用。選擇此方案是為了共用同一套 ACL 與交易語義，省去額外服務或圖庫的同步。

| 物件 | v1 欄位及不變量 |
|---|---|
| AssetRef | `{registryId,assetType,stableId}`。類型為 `skill,suite,workflow,agent,tool,contract,prompt_rules,knowledge`；主、子為邊角色。IDs 在新傳輸用非空不透明字串，原生數字主鍵以無損十進位字串轉接，舊協議型別維持。registry 取自可信部署及來源綁定，namespace 由權威記錄驗證；名字、slug、owner、namespace 均不可替代主鍵 |
| VersionRef | `{assetRef,immutableVersionId}`，ID 在同資產內唯一。精確讀取及提交不接受浮動識別；`resolvedVersion` 為對應版本標籤，`namespace` 為權威 namespace 識別，兩者均須與已核實記錄相符 |
| Asset | `assetRef,namespace,name,businessCategory,creatorId,maintainerIds,ownerId,risk,visibility,sourceMode,authorityId,approvedVersionRef,sourceHealth`。唯一內容權威；原生沿現有 ACL。使用者 ID string。舊記錄缺合法責任人時 `ownerId:null` 並示待補；未核准指標為 null |
| Version | `versionRef,resolvedVersion,governanceState,nativeState,sourceSnapshot,testEvidenceRefs` 加上型別描述符及固定邊。原生狀態由權威服務提供，外部 `nativeState:null`。快照分別保存適用的 `externalRevision`、`packageFingerprint`、`complianceSnapshotDigest`，未知留空，摘要用途不可互換。證據採 ACL 保護的不透明參照 |
| Source health | `state:healthy\|unavailable\|drifted\|unverified`、`observedRevision`、`checkedAt`，無觀測或時間則為 null。觀測不更新核准引用。不可變 revision 以核准權威的人工作證或受控合成 fixture 驗證，無可採信證據不能核准；任意 URL 不進入抓取流程 |

原生資產用權威表或可重建的唯一治理索引，原生 Suite 邊從原版本成員產生；下游只寫治理增量。Phase 1 資產型別管理深度依 PRD §4。外部 Skill／Suite 只登錄參照；原生 Workflow、Agent、Tool、Contract、Prompt/Rules 可保存描述或受控內容；Knowledge 限外部。

| 治理動作 | 從 → 至 | 提交條件／結果 |
|---|---|---|
| 登錄／新版本 | 無 → `draft` | 資產維護授權；新增版本引用，草稿編輯須帶當前修訂標記 |
| 送審 | `draft → pending` | 鎖定候選快照及邊；保留原核准指標 |
| 退回 | `pending → draft` | 業務審核權；保留歷次決策稽核 |
| 核准 | `pending → approved` | 業務審核權，固定來源驗證、必要依賴與有效圖通過；交易內切換指標並稽核；舊核准快照仍可追，未自動採用 |
| 停用／封存 | `approved → disabled`；`disabled → archived` | 審核權及目標範圍；撤去該版本作現行核准的資格；若是指標所指則置空，無自動回退。歷史保留且再讀時裁權 |

未納入企業治理的原生記錄顯示 `ungoverned`，舊分發仍按原生狀態。原生 published 不隱含企業 approved；必要原生依賴仍須滿足原生的可用及 ACL 規則。Run 入站核對精確版本及已核准 source 範圍，接受執行證據本身不授予企業核准。核准後的版本內容與邊不可修改，重作必須建立新版；退回的候選可按草稿流程修正。無效轉移或過期修訂回 409，原指標、快照與稽核一致提交或回滾。原生刪除政策保留；歷史 tombstone 只放穩定識別和已准許快照，無法確認 ACL 不顯示。

V134 在原生 Skill 版本刪除時，為已核准的治理關係、已發布或撤回的 Suite 成員及已接受的 Run 保留固定版本識別、版本標籤、建立時間與 namespace ID。原資產仍存在時按目前目錄管理權裁權，整個資產刪除後限目前的原 namespace OWNER／ADMIN。精確版本讀取用 `nativeState: DELETED` 標記歷史，來源快照、描述與證據留空，既有下載、刪除與稽核流程照舊。入站以版本列共享鎖維持查核至收件提交。刪除先提交時拒絕新收件，收件先提交時刪除保留該版本的歷史識別。必要依賴核准仍要求即時有效的原生版本。V134 啟用前已刪除的原生記錄無法從版本權威重建，保持不可查。

### 2. 版本邊、核准與影響

`Edge = {from,to,kind,required,role,stepId?,displaySnapshot?}`。兩端皆 VersionRef，role 可區分 entry／main／child 及用途。Workflow 步驟使用同版唯一 stepId，入口有效，前置 ID 必須可解析。先驗步驟 DAG，再驗資產執行子圖。型別白名單如下，未列組合或違反 required 規則拒絕。

| kind | from → to | 參與執行 DAG | required 約束 |
|---|---|---|---|
| entry | workflow／suite → skill；workflow → workflow | 是 | 必需；原生 Suite 沿權威入口語義 |
| invokes | workflow／agent／skill → workflow／skill／agent | 是 | 明示 |
| member | suite → skill | 否，除另投影為 entry | 明示；原生 Suite 以權威固定成員及原驗證為準，必要成員仍驗有效可用 |
| requires | workflow／skill／agent／tool → workflow／skill／suite／agent／tool | 是 | 必需 |
| implements | workflow／skill／agent／tool → contract | 否 | 明示 |
| consumes | workflow／skill／agent／tool → contract／knowledge／prompt_rules | 否 | 明示 |
| produces | workflow／skill／agent／tool → contract | 否 | 明示 |
| uses_tool | workflow／skill／agent → tool | 是 | 明示 |
| references | 任一類型 → 任一類型 | 否 | 僅註記，須為 false |

核准驗所有存在的執行邊，即使是 optional；對必要邊及其必要依賴檢查目前從核准主體可見且有效可用。無權及缺失使用同一安全結果。首選 PostgreSQL 全域交易級治理圖寫入鎖；取鎖後以新狀態重新載入所有會影響判定的記錄。核准、停用、封存及其他改有效圖的治理提交沿同一鎖順序。原生狀態依權威記錄與其既有鎖／一致性點重新驗證；不得先讀後以舊值核准。實測若需改為可序列化交易及有界重試，須保留同一可觀察不變量。鎖超時或交易失敗保留舊指標，不能部分核准。

受權影響從指定精確版本或資產的可見版本出發，以類型化版本 ID 去重，先裁邊及兩端才擴展。只回可見的直接／間接候選、責任人和授權範圍內的深度／節點上限提示，同一可見子圖具有同一輸出。提示「只顯示你有權查看的依賴」恆定。深度、節點與頁量有界；上限由隔離性能查核及核定配置決定。升版、改名、停用皆只提供候選，人工送審新快照。

### 3. 授權與 v1 HTTP

共用前綴 `/api/v1/governance`。可信身分 ∩ 端點能力 ∩ 資源／namespace ACL ∩ 功能與狀態 ∩ 適用 source／分類政策。使用者 token 須顯式給新 scope；session 走同一業務動作裁權及既有 CSRF 防護。既有 `read`、`manage`、舊 wildcard 或 legacy scope 不擴張。專用 source token 綁單一 source、registry、範圍、分類及最高證據，取消既有 Session 或一般 token 寫事件的可能；雜湊儲存，輪替及撤銷可稽核。

| 主體 | 可授予的動作 / scope | 資源限制 |
|---|---|---|
| 員工 | `governance:asset:read`、`governance:run:read`、`governance:feedback:write` | 受權資產及本人經驗證 Run；L2 合法關聯 |
| 資產維護者 | asset read、`governance:asset:draft`、run read、feedback write | 獲授權資產／namespace；受權脫敏彙總，不自動取得其他人明細；回饋處置限明確分派 |
| 部門管理者 | asset read、run read | 經明確組織到資源映射而核發的範圍；逐筆他人明細另須有明確授權 |
| 業務審核者 | asset read、`governance:asset:review` | 受權核准範圍；不因審核權取得 Run 或來源憑證 |
| 來源操作人 | `governance:source:manage` | 明確委派來源的啟停、輪替、撤銷及健康；不授 Run 讀寫 |
| 受控 source service | `governance:run:ingest` | 指定來源、版本、範圍、證據與等級；無管理及查詢權 |
| 平台管理員 | 經明確角色委派授上述動作 | 平台角色不自動取得私人內容或 Run 明細 |

| 方法與相對路徑 | 能力 | 輸入 → `data` |
|---|---|---|
| GET `/assets`、`/assets/summary` | asset read | `q,assetType,namespace,ownerId,businessCategory,state,sourceMode,page,size` → 受權 `Page<Asset>`／類別、狀態、責任人及待處理依賴的受權計數 |
| POST `/assets`；POST `/assets/{assetType}/{stableId}/versions` | asset draft | 類型／namespace／權威／描述符或固定外部版本 → 新草稿及修訂標記 |
| GET `/assets/{assetType}/{stableId}`、其 `/versions`、`/versions/{immutableVersionId}`、其 `/diff?againstVersionId=…` | asset read | 同 registry 的固定參照 → Asset、版本分頁、Version、受權同資產版本差異 |
| PATCH 固定版本路徑；POST 其 `/submit` | asset draft | 草稿欄位／邊及 `expectedRevision` → Version |
| POST 固定版本路徑 `/review` | asset review | `expectedRevision,decision`（`return,approve,disable,archive`）→ Version 及當前核准指標 |
| GET 固定版本路徑 `/dependencies`、`/impact` | asset read | `depth,page,size` → 分頁受權前／反向版本關係及可見截斷訊號 |
| POST `/runs/events` | run ingest | 單筆 v1 event → 同一耐久 receipt |
| GET `/runs`、`/runs/summary`、`/runs/{sourceId}/{runId}` | run read | `from,to,assetType,stableId,immutableVersionId,sourceId,evidence,state,actorId,page,size` → 可見明細分頁／授權彙總／詳情。僅彙總授權不取得逐筆資料 |
| POST `/feedback`；PATCH `/feedback/{feedbackId}` | feedback write | L2 受權 `target,category,rating,summary` 或負責人／處理狀態及 `expectedRevision` → 安全回饋資料 |
| GET／POST `/sources`、GET／PATCH `/sources/{sourceId}`、POST 其 `/credentials`／`/credentials/{credentialId}/revoke` | source manage | 受權治理或健康；登錄只建立停用來源；PATCH 啟停；發行一次性憑證；撤銷回傳安全狀態 |

路徑 ID 為單段 URI 編碼的識別，禁止用標籤替代；查詢的 registry 取自可信部署，不從自由參數切換。各 GET 的不適用參數不接受；summary 使用相同業務篩選且不收 `page,size`。頁碼 0 基；分頁 `{items,total,page,size}` 從同一授權集合得出。缺省與上限由實作在 OpenAPI 公開並用隔離測試確認。Run 時間參數須成對，提供時要求 from < to；未提供時以經核定的有界期間查詢。固定版本篩選必須含 assetType 與 stableId，資產篩選不得猜測缺失型別。共用穩定排序及 ID tie-breaker，資產按名稱／AssetRef，版本按建立時間倒序／VersionRef，Run 按觀測開始（缺則首收）倒序／sourceId、runId。空集合 `items:[]`，特定不可見項用 404。彙總與明細共享 ACL、時間及版本規則；僅獲彙總者無法以個人篩選或小範圍推知私人明細，具體披露控制須經企業政策核定。

成功 HTTP 200、`code:0`，既有 envelope `{code,msg,data,timestamp,requestId,errorCode?}`。錯誤 `code` 等於 HTTP status，`data:null`，採安全本地化文案與機讀分類。網關與安全鏈須保留 HTTP 分類且不回敏感內容；既有 envelope、請求追蹤及限流標頭做契約測試。

| HTTP / errorCode | 情況 | 重試 |
|---|---|---|
| 400 `INVALID_INPUT`／`UNSUPPORTED_SCHEMA` | 格式、未知欄位、受禁資料、unsupported schema | 修正前不重試 |
| 401 `UNAUTHENTICATED` | 無、無效、過期或撤銷的憑證 | 停舊憑證 |
| 403 `FORBIDDEN`／`SOURCE_DISABLED` | 缺能力／越級；後者只對已驗證且對應該來源的投遞者 | 停該路徑 |
| 404 `RESOURCE_UNAVAILABLE` | 缺失或隱藏目標／版本、跨授權域參照 | 同安全回應，不重試 |
| 409 `CONFLICT` | 序號或內容衝突、過期修訂、非法狀態或核准前置失敗 | 讀回或修正，不盲重送；隱藏依賴與缺失依賴共用安全分類 |
| 413 `PAYLOAD_TOO_LARGE` | 讀取限額超過 | 不重試原內容 |
| 429 `RATE_LIMITED` | 達速率上限 | 對已合法入隊事件有界退避，遵守有效 Retry-After |
| 503 `TEMPORARY_UNAVAILABLE`／`INGEST_DISABLED` | 暫時收件故障；後者代表關旗 | 暫時故障有界重試；關旗終止傳送 |

### 4. 入站 v1、收據與重播

事件白名單必填 `schemaVersion:1,eventId,runId,sequence,eventType,occurredAt,adapterVersion,versionRef,namespace,resolvedVersion,evidence`。可選 `rootRunId,parentRunId,attempt,packageFingerprint,externalRevision,complianceSnapshotDigest,traceRef,errorCategory,durationMs`。所有 ID 受長度及字符約束；`sequence` 為正整數、`attempt` 為正整數、`durationMs` 為有可信證據的非負整數。時間使用帶時區的 RFC 3339 並轉為 UTC。root 和 parent 必須同源且同授權域、存在時可互證且不可成環。子 Run 必須給 root 和 parent；根省略兩者，子證據不推定根開始。可選欄位於未知時省略，未知 enum／顯式 null 不合法。指紋等欄位適用且能取得時送出，服務端各自比對權威版本；不得藉不同摘要補證。錯誤只採分類 enum；准許枚舉、長度、時鐘偏差、速率與上限須於發布前核定、配置並寫入 schema 或操作設定。本期不承諾未核定數值。

```json
{
  "schemaVersion": 1,
  "eventId": "evt-demo-1",
  "runId": "run-demo-1",
  "sequence": 1,
  "eventType": "started",
  "occurredAt": "2026-11-30T02:10:00Z",
  "adapterVersion": "1.0.0",
  "versionRef": {
    "assetRef": {"registryId":"demo","assetType":"skill","stableId":"101"},
    "immutableVersionId":"201"
  },
  "namespace":"demo",
  "resolvedVersion":"1.0.0",
  "evidence":"runtime_observed"
}
```

可信認證填 `sourceId,actor,receivedAt,classification`；actor 是 `{kind:person|service,id}`，person 要可信委託，否則用已認證服務主體，歷史未驗身分只分組為 unknown。body 自報欄位拒收。證據可為 `runtime_observed,adapter_reported,self_reported`，source policy 限值及可信觀測端限定升級；認證資料來源不證明業務結果。

大小閘門先於 JSON 解析，串流也要有界。source/scope/政策 → 結構／秘密驗證 → 精確版本／ACL → 交易內與來源停用／憑證撤銷序列化並重查 → 接受收件與投影或耐久待投影標記同交易 → commit 後回 receipt。投影暫不可用時可接受已安全寫入 ledger 的事件，查詢顯示待投影／品質異常並可重建；ledger 或耐久標記寫入失敗不得回成功。先驗當前權限再讀去重資料。拒收僅留安全分類與計數，沒有成功稽核。

`(sourceId,eventId)` 與 `(sourceId,runId,sequence)` 以 PostgreSQL unique 保護。以衝突安全的插入及重讀比對，避免將相同重送做成第二份紀錄或讓衝突回滾掉既有事件。Canonical hash 基於通過驗證後的 v1 型別化欄位，時間轉 UTC、物件鍵排序、欄位缺失依 v1 規則正規化，排除服務端時間與每次請求的 header。比對原認證主體／委託、版本與分類等不變條件。相同內容回同 `data:{schemaVersion,receiptId,sourceId,eventId,runId,sequence,receivedAt}`；外層 requestId 和 timestamp 屬本次請求。同 ID 異內容、同序號異事件、同 Run 不同已驗身分或固定版本不覆寫，只增加受權品質分類。排隊前後版權限變動無法重驗時依拒絕處理；保留期／關聯處置見第 5 節。

合成事件首次接受及有權重送的回應皆為 HTTP 200，回執內容如下，外層請求資訊可變。

```json
{
  "code": 0,
  "msg": "Accepted",
  "data": {
    "schemaVersion": 1,
    "receiptId": "receipt-demo-1",
    "sourceId": "source-demo",
    "eventId": "evt-demo-1",
    "runId": "run-demo-1",
    "sequence": 1,
    "receivedAt": "2026-11-30T02:10:01Z"
  },
  "timestamp": "2026-11-30T02:10:01Z",
  "requestId": "req-demo-1"
}
```

| 事件／狀況 | 讀模型 |
|---|---|
| 報 `started` 且具可信開始 | 沒有終結時 `running`；逾時 `incomplete`，無可靠開始／終結為 `unknown` |
| 來源支援且依序 `paused`／`resumed` | `paused`／回 `running`；終結後不重啟。未支援來源不得推估暫停 |
| `succeeded`／`failed`／`cancelled` | 接受排序後的合法終結；缺開始、缺父關聯或時間線尚待核實標 `pending_reconciliation`；晚到 started 或父補齊後重算仍保留合法終態 |
| 兩個皆通過事件驗證但互斥的終結 | `conflict`；接受的事實留稽核，從成功／失敗的計算排除。遭拒碰撞不改已接受狀態 |
| 根／父晚到或關聯無法驗證 | 暫待對帳；跨域、自指、循環拒絕。晚到揭示的違規關聯隔離，不能用待核項生成假根或子；已接受紀錄可稽核 |
| Runtime 重試 | 新 runId，可帶 attempt；同一次 HTTP 補送沿原 ID 與序號 |

重播按 sequence 驗證合法狀態、證據及父子約束。Run 的唯一開始以可驗的 started 確立；重複且矛盾的開始標待對帳。對同一已接受 ledger 的重播結果與抵達順序無關；遭拒的鍵衝突依先提交者保留原有接受結果。使用者停止等候或逾時不推定 Runtime 失敗。開關、來源及撤銷在可觀測的提交點生效；已提交但 HTTP 回應遺失可在仍有權且來源啟用時取回原收據。停用資產版本禁止新採用。對既有 Run 的延遲終結是否仍准投遞，須由 G1.5 確認 source 歷史版本授權，未核定時拒絕且顯示未完結；不得用現行核准指標替代版本。待停用後禁止新接收，已授權歷史依其保留政策查詢。

### 5. 最小資料、目的地與補送

| 資料級別／位置 | 准許 | 拒絕及保存邊界 |
|---|---|---|
| L0 未核准 | 無 | 預設停用；不得排隊或發送 |
| L1 Hub ledger／本地 outbox | v1 最小執行元資料，traceRef 只接受不透明本地識別 | 原文、秘密及未允許欄位在落盤前拒絕；outbox 限本地權限，與來源及目的地綁定 |
| L2 回饋 | 場景核准、可見 Run 或 VersionRef、受限分類／評價／脫敏摘要、負責人及處理狀態 | 只走回饋 API；無附件或任意文件。跨目標、秘密、長正文拒絕；維護者只依分派及授權看可見回饋 |
| 稽核、品質、日誌 | 最小可信主體、動作、目標識別、時間、requestId、安全分類及計數 | 不含原始事件、對話、輸入輸出、文件、私鑰、token、Cookie 或秘密；禁止轉送到站點分析、OTLP、模型或其他外部服務 |

Wrapper 在排隊前校驗允許的 TLS 目的地、設定及 L0/L1 狀態，拒重導、公開 fallback、任意 URL 或跨來源憑證。票據只依精確 eventId/sourceId/sequence 對帳，逐筆耐久 ACK 才清。斷線及重啟從同一 outbox 重送。有界退避、容量、TTL、損毀、排隊逾期或永久拒收具本地可見分類；停設定或收到撤銷／停用訊號即停傳，不自動重定向或清除證據。Hub 只顯示能證明的收件、重送／拒收統計與品質，離線端佇列不可見時明示未知。員工告知、允許範圍、L2 規則、outbox／ledger／回饋／歷史快照／稽核的保留、刪除與去識別政策須核定，並演練索引、投影、備份與刪除一致性後才可正式採集。不可將未知政策當成無限保留或默認啟用。

### 6. 管理頁、指標與客戶端

頁 A 由總覽、清單及詳情進到固定版本／差異／審核、關係和影響面板。Workflow 使用可驗前置和契約的結構化表單。頁 B 提供總覽、受權過濾及 Run 時間線、基本回饋和來源管理；回饋新建記錄可信作者、L2 核准範圍及受權負責人，提案狀態為 open、in_progress、resolved，由具分派權限的人處置並稽核。關聯在建立時固定為一個 RunRef 或 VersionRef；RunRef 為 sourceId／runId，版本由 Run 權威讀回。撤權後列表、詳情與互跳重查目標可見性。回饋欄位枚舉及適用角色須與核定 L2 企業政策對齊。從 A 的資產或固定版本帶篩選到 B；由 B 歷史精確版本回 A，無權時使用一致的不可見行為。顯示載入、資料空、無權、未知、待對帳及暫時故障。Web 使用現有 React、TanStack Query、i18n 與共享元件，快取鍵涵蓋主體、registry、namespace、filters 和分頁，切換身份不展示前一主體資料。正式頁面實作前讀取專案視覺及元件正文。

| 口徑 | 可觀察規則 |
|---|---|
| 期間 | `[from,to)` UTC；有可信開始者按開始時間，無可信開始的接收資料只入按首收時間的品質桶。企業時區影響顯示和 UI 期間轉換 |
| 工作 | 可信開始且根穩定的唯一 `(sourceId,runId)`。有可靠開始的互斥終結仍計一次工作，開始／根本身有爭議僅待對帳 |
| 單資產 | 按真正觀測的固定版本計唯一 Run，根子不相加為工作數；低等級證據獨立分布 |
| 活躍 | 已驗個人按 ID 去重，服務／未知分列；僅有受權彙總時不回個人識別 |
| 成功率 | 主指標基於可採信觀測；`succeeded/(succeeded+failed)`，分母零為 null 並顯示 N/A。取消、暫停、未完結、未知、衝突、待對帳分列。不是業務驗收評分 |
| 下載／安裝及覆蓋 | 分開展示；僅就可知試點分母對帳，未知為 null。無回傳時只說明可見資料集合，來源可分未接入與已接入 |

Web 以建置設定 `VITE_GOVERNANCE_TIME_ZONE` 指定核定的 IANA 時區。未指定時使用 UTC。無法唯一換算的日光節約時間須在表單更正，服務仍接收 UTC 區間。具混合授權的主體以 `GET /api/v1/governance/runs/summary?aggregate=true` 取得上一個完整 UTC 月的彙總授權範圍。此查詢套用相同的最小組合門檻，拒絕篩選且省略識別分組。明細與月度彙總在 Web 各自顯示。

CLI 契約提案為 `skillhub governance assets|version|dependencies|impact --json`，沿用逐 registry 登入、輸出與退出碼規則，固定版本操作必須給資產型別、stableId 與 immutableVersionId。MCP 本地 stdio 提供 `list_assets,get_asset_version,list_dependencies,get_impact`，使用各呼叫主體 token，僅接相同 REST，不以共享管理員身份代理其餘工具。wrapper 是獨立受控試點，與 stdio 查詢分開，不作每次安裝的自動 hook。

W1 由合成分類步驟的外部可信觀察器取得 manifest 摘要、已釘 runtime／adapter 版本、來源與主體、唯一關聯與步驟起訖；模型無法直接寫觀察器。真實起訖必須與固定版本配對。優先驗 Codex 受控步驟與工具 JSONL 項的配對，另對 Claude Code 的工具前後 hook／stream 做版本化相容查核。具體可採信事件以 W1 證據固定，只取許可欄位，不保存完整 stream。負例包含只讀、安裝、自述、錯版及取消。W1 證據只證明可行性，T05 仍需用治理 REST、收據及該候選 Run 查詢驗收 AC08。缺可信邊界或無法做隔離試點時停在 W1。

## Risks / Trade-offs

- 投影容易失去刪除或授權同步。採權威查詢、受權 tombstone、預設拒絕與可重建索引，需驗從列表到總數、關係與互跳的所有拒權面。
- 鎖使圖核准互斥，需用跨 namespace 交易及執行計畫確認可接受性；效能門檻待核定。來源停用、撤銷與接收用一致鎖順序避免競爭，測試保留實際交錯及結果。
- 外部健康與可靠觀測受實際來源能力限制。人工驗證或固定 fixture 可用於首期，來源未驗與未知覆蓋率仍可視；不由程序退出推定結果。
- 組織到 namespace、摘要可取性、回饋披露政策、時區、限額、保留／刪除及可觀測層級在對應關卡核定。現有 G1.5 只核 W1 的可行性、隔離及契約，正式採集另須企業授權。

## Migration Plan

Expand-first Flyway，依最新主線由整合者排序版本號；索引分批且可重跑，依唯一鍵核對資產、受限資料及版本引用，先保留舊讀寫。新治理接入開關預設關閉，關入口後 Registry 繼續服務，Flyway 仍會啟動。各工作包有專用 Compose project、私有 network、DB／cache／物件儲存／volume、loopback 埠、測試帳號及寫入路徑；先檢查解析後配置，預檢要實際證明資料無交叉。無法同時兩套時經主控批准採串行，每套仍與既有服務隔離。

具備目錄讀取權限的使用者查詢 `GET /api/v1/governance/assets/capabilities` 時，停用狀態回傳 HTTP 200、空字串 `registryId` 及空的草稿命名空間與外部來源清單。控制台用此結果隱藏目錄入口。目錄資料讀寫仍回傳 HTTP 503。

T07 記錄舊映像 digest、Flyway 版本、候選 SHA、各版本資料核對與舊應用對新 schema 的啟動及原生讀寫。優先關治理旗並保留資料；舊映像不相容時以已核定、獨立副本的相符備份演練還原。無自動 down migration、Flyway 歷史篡改或以刪資料取得通過。正式還原的資料損失窗口、停寫與執行權限須另核。
