# G1.5 技術可行性驗收（W1）

需求：[Issue #7](https://github.com/lunklin/skillhub/issues/7)、[已合併 PR #10](https://github.com/lunklin/skillhub/pull/10)、[W1 Issue #11](https://github.com/lunklin/skillhub/issues/11)。基線 `2f908c6657b7b0d5de0ab44028ebe3e80184c341`，文件與 PR #8 的兩個 v1.0 blob 一致，並非以文件分支 head 代替 merge SHA。

**主控建議：暫不進入 W2。** 正式 OpenSpec 已形成、隔離試驗通過。真實 Codex 確實發出了工具呼叫，未在同一次試跑取得與固定版本步驟配對的終結收據。離線重播能執行同一合成樣本並產生完整起訖；它證實 wrapper 可用，但不足以解除 W1-B 門檻。本目錄是隔離驗證用程式與可公開的合成證據，不是 Hub 產品服務或正式採集管線。

## W1-A — 工程契約

[Proposal](../proposal.md)、[Design](../design.md)、[五項能力](../specs/)、[雙向驗收矩陣與工作分派](../tasks.md) 對應 A01–08、B01–06、D01–07 與 AC01–20。`openspec validate add-cheery-phase1-asset-governance --strict` 通過；`status` 四種規劃產物 done；唯讀 `instructions apply` 取得 8 份 context 文件與 14 項 checklist。這不表示產品功能已實作。W2–W5 不屬本次變更。

## W1-B — 哪些東西確實發生

| 性質 | 輸入與證據 | 觀察／界線 |
|---|---|---|
| 啟動失敗，沒有 Agent turn | [bootstrap-failure.json](evidence/bootstrap-failure.json) | CLI 拒絕同時使用 `--trust` 與 `--ignore-user-config`。以無登入 profile 重現啟動錯誤後，改用只含訂閱認證入口的臨時 profile，無需忽略使用者配置檔。此失敗非 Agent 執行。 |
| **真實 Codex Agent** | Codex CLI 0.172.0，ChatGPT 登入、申請 Sol、read-only sandbox、空 workspace、僅合成輸入。[CLI 結果](evidence/agent-live.json)、[最小化原生事件](evidence/agent-live.jsonl)、[版本 pin](evidence/pins.json) | 1 次真實 turn、2 個不同 tool item；`sample-ok`、`sample-invalid` 各有原生 `item.started/completed`。CLI exit 0。沒有對應 correlation、沒有可信觀察器 journal；不能算為兩次 Skill Run、成功、失敗或任何子步驟。無法從當時保留的欄位斷言根因，更不能把模型輸出 `DONE` 當證明。 |
| **無推論的真實 CLI 介面重播** | [replay.py](runtime/replay.py) 用另一個無憑證 `codex app-server` 的 `thread/start`、`mcpServer/tool/call`，只重送上列兩項固定請求；不送 `turn/start`。[回執](evidence/replay-receipts.jsonl)、[12 筆步驟記錄](evidence/replay-boundary.jsonl) | 每個 fixture Workflow 有入口與實際執行的 classifier 子程序，3 節點各有開始／終結；正例成功、刻意無效樣本失敗。回執 correlation 對到各自根 Run，實際子節點透過 parent 連結；fixture 逐次檢查 descriptor＋程式指紋。兩種結果都在 **重播** 發生，沒有替原 live turn 補造 12 筆歷史。不是辨識任意原生 Skill 載入的 hook。 |
| **合成傳輸與負例** | [transport_test.py](runtime/transport_test.py)、[觀測結果](evidence/transport.json) | 真 loopback 連線中斷；兩筆 SQLite 待送事件於關閉／重開 DB 後仍在，第三筆有界拒絕；恢復後終結先送，201／重送 200，異內容／序號衝突 409，收據核對後清空。複製／讀取文件、純文字自述、錯版均無步驟 journal。測試子程序受中斷，只有 start 的合成 trace 不推定成功、失敗或不可見 child。這不是完整 CLI 安裝、整個 Agent 的取消、產品 PostgreSQL 投影或生產 outbox。 |
| **另一端工具相容檢查** | Claude Code 2.1.332 的 `--help`：「`--include-hook-events` … only works with `--output-format=stream-json`」 | 有候選 hook 事件通道；未做 Claude 模型試跑，欄位粒度及能否可靠標識 Skill 仍未知。僅靠 session 或 tool event 不給 `runtime_observed`。 |

資料最小化：`agent-live.jsonl` 是從 CLI JSONL 當場選取的原生事件欄位，不是完整 transcript。沒有保存 prompt、模型回覆、帳號、憑證、原始業務輸出或私有服務位址。`replay-receipts.jsonl` 是測試端依重播結果產生的配對記錄，`replay-boundary.jsonl` 是觀察器自己的原始事件。連線使用 loopback HTTP 僅供合成 fixture，不是正式環境 TLS、認證來源或 server-verified actor 的驗收。試驗沒有連接 SkillHub 正式資料庫或 Run 服務。

**限額內的修正與複驗。** 初版 live 將 journal 放在 workspace 外指定的交付目錄；新版本在隔離 profile 同一臨時根的 workspace 外收件，結束後才輸出最小證據，並驗證 12 筆步驟、兩次根回執、版本與 parent。使用無推論 app-server 在該配置重播兩輪通過。實際 live 工具錯誤類別初版未保留；新投影會保留 `toolStatus/toolError`（若 CLI 提供），不留錯誤原文。單次 W1 live 試跑已使用，不以額外模型請求或更寬 sandbox 來宣稱成功。下次受控試跑的通過條件是**同一 live turn**的原生 call、不可變步驟起訖、來源主體及回執可配對；上一輪 ID 不可沿用。

## W1-C — 隔離與復原

同一基線開兩個一次性 detached Git worktree，各有不同的 Compose project、臨時設定和合成資料。在本機已有映像下 `--pull never`；DB 不發布 host port，兩個 PostgreSQL 各用專屬 internal network、獨立密碼和命名 volume；各有只讀靜態合成頁，由 loopback 動態埠提供 HTTP。這是下階段 CI／Preview 的隔離樣板，不是兩個正式產品頁的 E2E。

第一次嘗試把 HTTP preview 放在只有 internal network 的配置上，無法驗證預期的 loopback port，該次失敗並清理；[首次清理紀錄](evidence/isolation-first.json)。修正為專屬前端 bridge、明確動態 loopback 映射，DB 留在獨立 internal network。兩次重測成功，[最後一次實測](evidence/isolation.json) 包含合成 project、實掛 volume、實際動態埠與 DB 版本。可核對：

- 兩端讀回各自 marker 與 HTTP 頁（200），published ports 不同；雙向對另一個 DB 位址的 `pg_isready` 都回 2（無回應）。
- 在 A `pg_dump`、修改 marker、`pg_restore` 後讀回 `a`。單獨刪除 A 的測試棧，B 的 marker `b` 和頁面 200 均保持。
- 只清本次唯一名稱的 project/volume/network 與兩棵一次性工作樹；驗沒有本次 Docker 資源殘留，試驗前已運行的容器 ID 全部仍在運行。這不是對其他服務做完整功能或無中斷 SLA 證明；未操作既有服務的資料。

## 無推論重現

從本目錄執行，輸出使用不存在的檔案／目錄。需要本機 Python 3、Codex CLI（僅重播）及本機 Unix socket Docker Desktop/Engine、Compose、已快取的 `postgres:16-alpine` 與 `nginx:1.29-alpine`（僅隔離試驗）；可在專用 CI runner 使用，不新增常駐 workflow。隔離腳本由 Git 找到 repo，要求固定基線可讀。清理/還原限腳本新建的 fixture。

```sh
out="$(mktemp -d)"
python3 -B runtime/replay.py evidence/agent-live.jsonl "$out/replay"
python3 -B runtime/transport_test.py "$out/transport.json"
python3 -B isolation/verify.py --isolated-trial "$out/isolation.json"
```

離線重播**不會**重現 Agent 在 live turn 的決策。另一次 live 試驗使用 `runtime/trial.py --subscription-trial <新輸出目錄>`，必須有新的試跑批額，先查訂閱窗口與零追加費用，不應納入自動 CI。

## 後續波次與待決策

1. W1-A 可供技術評審；W1-C 已證明隔離樣板。W1-B 的 live 端到端仍缺證。建議只核准一次同配置的修正後 live 複驗；若仍無可信收據，記錄確切錯誤類別，回到 adapter 設計，不放寬權限或改用其他付費 Provider。
2. 只有觀測門檻通過、G1.5 人驗且介面凍結後才開 W2（T02、T04）。T03 依賴 T02；T06 依賴 T02＋T04；T05 依賴 T03＋T04；T07 依賴 T03＋T05＋T06。不得把 checker 的 `ready` 當放行。AC01–20 皆非本輪產品通過項目。
3. 需明確企業授權的來源主體與 namespace 映射、時間／容量／保留政策、停用版本的晚到終結授權等，依 design 留待對應關卡。所有 fixture 與證據只使用合成資料，尚無正式員工採集或部署。
