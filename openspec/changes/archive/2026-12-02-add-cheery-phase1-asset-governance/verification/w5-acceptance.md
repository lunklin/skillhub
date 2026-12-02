# W5／T07 整合驗收矩陣

產品候選 `1a2c648c387f9e222cb6bea312e824904b4b37cc`，Git tree `dca6c50d207f6697d766527748d9ec7f971aa379`。PR 基準為主線 `d39d5881cb15a3d2652aaa5971ceeaf38f8f1a20`。W5 於 2026-12-02 使用獨立 PostgreSQL 16、合成身分、套件、事件與資料卷，AC01–20 全數通過。產品負責人已確認人驗，Preview 已撤場。驗證 head `49d4d93b` 與合併版 `3f73ccd7` 的 Git tree 相同。[驗收契約](../tasks.md#追溯與驗收) · [W5／T07 結案](./issue-acceptance.md#w5t07-結案)

| 案例 | 結果 | 可核對的觀測與限制 |
| --- | --- | --- |
| AC01 八類、同座標與 ACL | 通過 | 在 V135 合成庫移除一筆原生搜尋文件，實跑管理端重建兩次。每次均重建為一筆，索引沒有重複，留下兩筆維護稽核，無權身分回 403。治理目錄由權威表即時投影，重建前後八類 ID、分頁、詳情、來源、owner、篩選與總數一致。兩個 Skill 與同座標 Suite 各保留一筆，另有一筆未指派 owner。[P1] [E7] |
| AC02 兩個 Workflow 共用固定子版本 | 通過 | 兩個合成 Workflow 各核准後，同一 Skill 固定版本的反向結果各出現一次。角色、步驟、契約及工具在 PostgreSQL 核對，瀏覽器與 API 皆讀回相同依賴。[P1] [E2] |
| AC03 升版、改名與刪除歷史 | 通過 | 精確版差異及改名之後仍保留版本引用。瀏覽器從 Run 回到 1.0.0，雖有 1.1.0 可用。候選實際硬刪後，原套件及下載移除，受權人仍可查歷史識別和既有 Run，外部帳號讀回 404。[P1] [P2] [E2] [E3] |
| AC04 權限、失效、併發成環與隱藏中介 | 通過 | PostgreSQL 第二交易等鎖後讀取首筆已提交的圖並拒絕成環，核准指標未部分更新。缺失與不可見必要邊同樣拒絕。隱藏中介未改變查詢結果或截斷資訊。[P1] |
| AC05 外部版本漂移、失效與未驗 | 通過 | 以合成權威觀測先核准固定 Knowledge。改為 drifted、unavailable、unverified 後，依賴該版的新 Tool 候選逐次核准均回 409，既有指標保留且新指標為空。後端位於隔離內部網路，觀測以本地資料庫供應。[P1] [E5] |
| AC06 治理生命週期與原生發布 | 通過 | 真 PostgreSQL 覆蓋退回、改稿、鎖定核准、停用、封存及失敗回滾。實際瀏覽器由獨立審核人核准，未委派與外部帳號遭拒。原生 Suite 狀態及下載權限各按原生規則，另以掃描後發布驗證。[P1] [E2] [E3] |
| AC07 讀取與草稿不計執行 | 通過 | 本次候選先驗精確版下載、CLI 安裝、讀檔及建立草稿，前後 Run、工作數與成功率分母均為零。另一組 Suite 安裝前後的 5 個帳冊事件、3 個投影與指標不變。低證據事件不增加可信計數。[P2] [E2] [E5] |
| AC08 真實 Agent 與另一端相容 | 通過（組合證據） | T05 真實 Codex CLI 0.172.0 完成兩個合成案例，Claude Code 2.1.332 完成離線 hooks 正反例。將原觀測重新綁定到候選的固定合成版本，逐筆重播核得 12 個唯一收據、6 個可信 Run、2 個根工作及服務身分。重播保留事件相對時間及套件指紋，沿用原觀測而未新增模型 turn。[T05] [E5] |
| AC09 有證據的根子計數 | 通過 | 真 PostgreSQL 先裁權再計數，根不可見時不顯示其關聯。實際瀏覽器及 API 同為 1 項工作、2 個可信資產 Run、3 個可見 Run，僅自報無法增加可信計數。T05 真實適配器另有一根兩子的固定版本對帳。[P2] [E2] [T05] |
| AC10 分桶及成功率 | 通過 | 真 PostgreSQL 的 8 種狀態分桶確認可信成功、失敗分母為 2、成功率 50%，取消篩選的分母為 0、成功率為 null。固定 UTC 範圍及瀏覽器／REST 的 50% 結果互相核對。[P2] [E2] |
| AC11 競爭重送、亂序、兩種衝突 | 通過 | 真 PostgreSQL 同時重送取同收據，變更內容及序號碰撞遭拒。實際候選接受合成終結先到、父節點延遲及互斥終結，6 個收據完整，兩次投影重建後 Run 與指標相同。[P3] [E3] |
| AC12 斷線、重啟、失去收據 | 通過（複用客戶端證據） | T05 在隔離 HTTPS 入口中斷、提交後丟回應、重開同一 SQLite 後，共 12 筆逐一確認。試點程式從 T05 合併候選到本候選逐檔一致。本次重跑 6 項 outbox 測試含容量、TTL、錯收據與目的地綁定。[T05] [V] |
| AC13 憑證、偽造及跨界 | 通過（組合證據） | 候選的 HTTP／PostgreSQL 組合測試重驗失效來源、撤銷、越級、偽造身分、無收據與 ACL。僅彙總角色無明細、窄篩選或可推知小樣本。T05 實際入口的跨 Registry／namespace 和舊 scope 亦遭拒。[P1] [P2] [P3] [T05] |
| AC14 合成秘密、超限及出站 | 通過 | 固定候選的 outbox 對三項合成負例均拒絕入列，服務端獨立重送回 400、400、413 且無收據。可信 TLS 正例保存一筆收據，不受信任憑證、未核准目的地及 307 轉址皆未轉送。掃查 PostgreSQL 邏輯資料、兩個 SQLite outbox、服務與代理日誌及四份回應，合成標記與原始來源權杖均零命中。[P3] [T05] [E7] |
| AC15 舊版及 L2 回饋 | 通過 | 瀏覽器以舊版連回 Run，用已核准摘要送出 L2，指定負責人將狀態更新為處理中，資料庫成功稽核可讀回。無回饋權與無明細權分別遭拒，PostgreSQL 測試覆蓋無適用分級與重授權。此次流程無自動知識交接或 Issue 建立。[P2] [E2] |
| AC16 四端同主體一致 | 通過 | 固定候選的 Web、REST、CLI JSON、MCP stdio 從同一合成身分讀兩頁 26 筆、歷史版本、依賴與反向影響，內容一致。隱藏與不存在版本均同樣拒絕。比對略去 session 和唯讀 PAT 的兩個寫權提示與各次請求 ID。[E5] |
| AC17 來源狀態與未知涵蓋率 | 通過 | 同一 Chromium 與 REST 比對未接入、已接入無回傳及送件端離線三態。連線拒絕後 SQLite 保留一筆待送，UI 仍顯示範圍無可見回傳，來源的客戶端佇列深度顯示未知。涵蓋率、下載、安裝與成功率回 null，畫面顯示 N/A。[P2] [E2] [E7] |
| AC18 原 Registry 回歸 | 通過 | V127 合成備份還原升至 V135，三筆原發布稽核及既有版本保留。以 V127 原始碼建置的 CLI 在舊源庫和同一升級副本皆安裝原固定版。升級副本以實際掃描取得 SAFE 並經審核，公開搜尋、精確解析、下載均通過。一般 Suite 與參照型 Bundle 皆安裝兩個固定成員，落地檔案與原包一致，越權安裝不落檔。關閉治理入口後，搜尋、下載、舊 CLI 與匯入 Suite 仍可用。[E1] [E7] |
| AC19 停用／撤銷與收件競爭 | 通過（組合證據） | PostgreSQL 等鎖後在耐久收據交易重驗撤銷與停用，T05 的 outbox 重啟後仍暫停。同一合成庫依序停用來源、復啟後撤銷來源權杖，再換有效權杖測試全域收件停用，三次收件依序回 403、401、503，皆無新收據。每次拒收後舊 CLI 皆安裝固定 1.0.0，落地檔案與原套件一致。既有 Run 可讀，私有套件維持匿名拒權。[P3] [E6] [T05] |
| AC20 兩頁、升級、還原及回退 | 通過 | 兩頁以固定候選映像完成 Chromium E2E，產品負責人已確認 W5 人驗。隔離管理版 V132 先以備份還原再升到 V135，既有 132 筆保留。舊映像在 V135 正常啟動與下載，切回候選內容相同。標準路徑另有 V127→V134 舊版寫入證據與本次 PG16 遷移測試。回退應用映像後資料庫仍保留 V135。[E1] [E2] [V] |

## 證據與重現範圍

PR 在產品候選之上追加驗收紀錄及 staging dry-run 修正。以替身驗證舊 recipe 的 dry run 會執行 smoke，修正後僅列印命令。模擬 smoke 失敗仍保留 server 日誌、停止同一個 staging 專案及非零退出碼。驗收映像的後端與 Web 原始碼未變動。

- **P1／P2／P3** 是本次從候選 Git 封存解出完整源碼，以 JDK 21 與真 PostgreSQL 16 執行的 [目錄測試][P1]、[Run 查詢測試][P2]、[收件測試][P3]。與 [V132 雙路徑測試][migration]、[舊 Flyway 相容測試][legacy] 合計 41 項通過，沒有跳過。
- **E1** 是合成 V127 備份與舊應用實際讀寫，以及既有受管 V132→V135、備份還原、受管掃描審核與舊映像回退紀錄。受管 V132 checksum `541678036`、標準 V132 checksum `1457683211`。受管路徑追加 `132.1`、`133`、`134`、`135`。舊映像 ID `sha256:d71ac05b0d65ae78b53f9a8e326c3af93650a83bc8cb0e28bd207413e32624c9`。[部署與回退步驟][managed-runbook]
- **E2** 是候選在隔離瀏覽器的 E2E 與 CLI 0.3.1 測試。後端映像 ID `sha256:3015e343c78dc77158a091d672219b0800d43e32f275c926c3d5bae1667a15ec`，Web 映像 ID `sha256:6e79b3b91b6defa9b899d05352a5ecb5d9346f309019dca9536c86a07d44549f`。合成資料的兩頁操作、角色差異、根子與 L2 回饋均有自動化證據，另有產品負責人簽核紀錄。撤場時指定合成 Workflow 仍待審、指定 Run 無回饋，使用者簽核未逐項指定操作。
- **E3** 是同一候選 JAR 經獨立 V135 資料庫的本次重跑。六項收據與三個 Run 逐項比對，兩次投影重建一致。實際掃描回 `SAFE`，審核前匿名不可下載、外部審核回 403，指定審核人核准後匿名搜尋、精確解析及 ZIP 下載通過，`SKILL.md` 位元組與來源一致。
- **E4** 是固定候選的既有隔離追加驗證。Bundle 確認重送取得相同 operation，只新增一份 SuiteVersion 和一筆 operation。停用全域收件時回 `503 INGEST_DISABLED`，既有資料與固定版套件可讀。E1–E4 的含本機環境資訊與脫敏前備查資料由維護者在私有證據封存保存。
- **E5** 是固定候選的 Loopback HTTPS 試驗。四端比對 26 筆、兩頁，舊版下載和 CLI 安裝、讀檔與草稿流程使 Run 指標保持零。重播 12 筆原觀測後逐筆核對 Run 詳情、時間線、收據及固定版本，兩個根工作，成功率 50%。外部身分回 404，撤銷後舊 Run 與原生精確版仍可讀。補驗八類合併查詢及外部版本健康轉移時，沿用此堆疊在全新合成庫執行。
- **E6** 是獨立覆核後的 AC19 補驗。由 T05 前的 `a4ad2fe87b3faab71475bbb69e8e0400e541ce5a` 建置 CLI 0.3.1。在同一隔離 V135 合成庫與候選 JAR，以獨立的安裝目錄逐次實跑 `install @<namespace>/<skill> --version 1.0.0 --dir <target> --json`。三次退出碼為 0，三份 `SKILL.md` 逐位元組等於來源 ZIP，6 筆事件、6 個收據與 3 筆 Run 投影的筆數及資料雜湊均一致。後端在全域停用時以同一 JAR 重啟，未發布宿主機埠。
- **E7** 是 AC01、AC14、AC17、AC18 的補驗。用產品候選映像及 V127 合成備份組成獨立 PostgreSQL 16、Redis、檔案儲存和內部網路，並在同一 V135 副本執行。AC01 實跑 `POST /api/v1/admin/search/rebuild` 兩次，恢復原生索引文件，逐欄對照 owner 與 outsider 的目錄輸出。AC14 用固定 T05 outbox、可信環回 TLS 與同一候選服務隔離驗證，擷取完整邏輯資料和日誌作本機掃查。AC17 保存三態 Chromium 畫面與對應 REST 概況。AC18 以舊原始碼 CLI 和候選 CLI 完成單一固定 Skill、普通 Suite、匯入參照 Bundle 的安裝，逐位元組讀回 `SKILL.md`。停用治理目錄、Run 讀取與收件後重跑原生搜尋、下載及安裝。全程未發布宿主機埠。
- **T05** 的真實模型 turn、故障注入及相容結果由 [T05 報告][T05] 保存。合併候選 `9a9a561d1471c0de1b3d540428f0f52dbbd9aff4` 到 W5 的 CLI、Web 及試點／outbox 目錄無差異。T05 的早期後端與本次候選不同，沿用時在矩陣標明適用層和限制。
- **V** 含 Closeout 的 35 項收件與 Bundle 專項通過，以及本次 41 項真 PostgreSQL 回歸。先前完整後端跑了 3,317 項，其中 28 項環境選配跳過、1 項 PG16／Flyway 9 JDBC 逾時，同候選單獨重跑及本次 41 項回歸的相容案均過。此處保留首跑結果。本次 Node 22 容器的 Web lint、typecheck、build 與 2,018 項測試通過。Mac 的 CLI lint、typecheck、build 與 1,062 項測試通過。Web 首次因工作目錄缺 checkout 根檔案失敗 2 項，改用完整候選後全套通過。PR #25 合併前 GitHub 無同 head 檢查紀錄，產品負責人核准本次以本機驗證替代。[PR #25](https://github.com/lunklin/skillhub/pull/25)

```sh
cd server
./mvnw -pl skillhub-app -am \
  -Dtest=CatalogPostgresTest,GovernanceRunReadPostgresTest,GovernanceIngestPostgresTest,ManagedV132MigrationTest,PostgresVersionCompatibilityTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

[OpenSpec 5.1–5.3](../tasks.md#5-w5--隔離整合相容與交付t07) 已完成。正式資料保留與去識別政策列為正式採集前的營運事項。[部署與回退紀錄](./issue-acceptance.md#正式部署與回退)

[P1]: ../../../../../server/skillhub-app/src/test/java/com/iflytek/skillhub/governance/catalog/CatalogPostgresTest.java
[P2]: ../../../../../server/skillhub-app/src/test/java/com/iflytek/skillhub/controller/governance/ingest/GovernanceRunReadPostgresTest.java
[P3]: ../../../../../server/skillhub-app/src/test/java/com/iflytek/skillhub/controller/governance/ingest/GovernanceIngestPostgresTest.java
[E1]: #證據與重現範圍
[managed-runbook]: ../../../../../docs/managed-skill-submission.md
[T05]: ./t05/README.md
[V]: #證據與重現範圍
[E2]: #證據與重現範圍
[E3]: #證據與重現範圍
[E4]: #證據與重現範圍
[E5]: #證據與重現範圍
[E6]: #證據與重現範圍
[E7]: #證據與重現範圍
[migration]: ../../../../../server/skillhub-app/src/test/java/com/iflytek/skillhub/db/ManagedV132MigrationTest.java
[legacy]: ../../../../../server/skillhub-app/src/test/java/com/iflytek/skillhub/db/PostgresVersionCompatibilityTest.java
