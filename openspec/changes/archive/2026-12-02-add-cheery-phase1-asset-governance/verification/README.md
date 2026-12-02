# G1.5 技術可行性驗收（W1）

需求：[Issue #7](https://github.com/lunklin/skillhub/issues/7)、[已合併 PR #10](https://github.com/lunklin/skillhub/pull/10)、[W1 Issue #11](https://github.com/lunklin/skillhub/issues/11)。基線 `2f908c6657b7b0d5de0ab44028ebe3e80184c341`，文件與 PR #8 的兩個 v1.0 blob 一致，並非以文件分支 head 代替 merge SHA。

**最新結論：W1-B 受控執行觀測門檻通過，提交 G1.5 人工驗收。** 經核准的單次真實 Codex turn 已取得同次固定版本起訖與兩筆根收據。W1-A 規格與 W1-C 雙棧隔離已有獨立審查，先前缺證的試跑與離線對照仍保留在下文。這是 W1 技術可行性證據，不是產品端 AC08 或 W2 開工授權。

### 單工具臨時核准：真實 Agent 結果

在 `9e065178d96ea39383ea14f11da0a20350a4dbd1` 的 `runtime/trial.py` 上僅為這一次 `codex exec` 加入 `-c 'mcp_servers.w1fixture.tools.run_pinned_sample.approval_mode="approve"'`。使用真實 Codex CLI 0.172.0、ChatGPT 訂閱路徑、申請 Sol、唯讀 sandbox、既有工具白名單。沒有改全域配置、重跑或使用離線 Responses 對端。[呼叫參數與原生事件計數](evidence/live-single-tool/invocation.json)：一次 exec、一個完成的 turn、兩個 MCP 呼叫項。

| 樣本 | 工具傳輸 | 業務結果 | 當次 Workflow 根收據 |
|---|---|---|---|
| `sample-ok` | completed | succeeded | `161a31f1-456d-47b1-ad77-ce3614f5ebe2` |
| `sample-invalid` | completed | failed（預期） | `967e9f67-1a62-469b-a0f0-ab440df2f57e` |

用 R2 已獨立複驗的 `verify_receipts` 讀回[真實工具事件](evidence/live-single-tool/codex-events.jsonl)及[同次步驟 journal](evidence/live-single-tool/boundary.jsonl)：兩個根收據逐筆配對，每個樣本都有 Workflow、entry、classifier 三層的開始／終結，共 6 個 Run、12 個事件。主控另核對時間順序、啟動與服務主體綁定、固定版本指紋、與既有回放 Run ID 無交集。負樣本的傳輸正常、業務失敗，並非因未執行而算作預期失敗。這次沒有另開模型做獨立複審；過去的審查判決只適用其當時的候選。

無推論重驗本次證據（從本目錄執行）：

```sh
python3 -B - <<'PY'
import json, sys
from pathlib import Path
sys.path.insert(0, "runtime")
from trial import verify_receipts
e = Path("evidence/live-single-tool")
calls = [json.loads(line) for line in (e / "codex-events.jsonl").read_text().splitlines()]
verify_receipts(calls, e / "boundary.jsonl", json.loads((e / "launch.json").read_text())["trial"])
print("live receipt verification passed")
PY
```

## W1-A — 工程契約

[Proposal](../proposal.md)、[Design](../design.md)、[五項能力](../specs/)、[雙向驗收矩陣與工作分派](../tasks.md) 對應 A01–08、B01–06、D01–07 與 AC01–20。`openspec validate add-cheery-phase1-asset-governance --strict` 通過；`status` 四種規劃產物 done；唯讀 `instructions apply` 取得 8 份 context 文件與 14 項 checklist。這不表示產品功能已實作。W2–W5 不屬本次變更。

## W1-B — 哪些東西確實發生

| 性質 | 輸入與證據 | 觀察／界線 |
|---|---|---|
| 啟動失敗，沒有 Agent turn | [bootstrap-failure.json](evidence/bootstrap-failure.json) | CLI 拒絕同時使用 `--trust` 與 `--ignore-user-config`。以無登入 profile 重現啟動錯誤後，改用只含訂閱認證入口的臨時 profile，無需忽略使用者配置檔。此失敗非 Agent 執行。 |
| **真實 Codex Agent** | Codex CLI 0.172.0，ChatGPT 登入、申請 Sol、read-only sandbox、空 workspace、僅合成輸入。[CLI 結果](evidence/agent-live.json)、[最小化原生事件](evidence/agent-live.jsonl)、[版本 pin](evidence/pins.json) | 1 次真實 turn、2 個不同 tool item；`sample-ok`、`sample-invalid` 各有原生 `item.started/completed`。CLI exit 0。沒有對應 correlation、沒有可信觀察器 journal；不能算為兩次 Skill Run、成功、失敗或任何子步驟。無法從當時保留的欄位斷言根因，更不能把模型輸出 `DONE` 當證明。 |
| **無推論的真實 CLI 介面重播** | [replay.py](runtime/replay.py) 用另一個無憑證 `codex app-server` 的 `thread/start`、`mcpServer/tool/call`，只重送上列兩項固定請求；不送 `turn/start`。[回執](evidence/replay-receipts.jsonl)、[12 筆步驟記錄](evidence/replay-boundary.jsonl) | 每個 fixture Workflow 有入口與實際執行的 classifier 子程序，3 節點各有開始／終結；正例成功、刻意無效樣本失敗。回執 correlation 對到各自根 Run，實際子節點透過 parent 連結；fixture 逐次檢查 descriptor＋程式指紋。兩種結果都在 **重播** 發生，沒有替原 live turn 補造 12 筆歷史。不是辨識任意原生 Skill 載入的 hook。 |
| **合成傳輸與負例** | [transport_test.py](runtime/transport_test.py)、[觀測結果](evidence/transport.json) | 真 loopback 連線中斷；兩筆 SQLite 待送事件於關閉／重開 DB 後仍在，第三筆有界拒絕；恢復後終結先送，201／重送 200，異內容／序號衝突 409，收據核對後清空。複製／讀取文件、純文字自述、錯版均無步驟 journal。試驗程序受中斷，只有 start 的實測 journal 不推定成功、失敗或不可見 child。這不是完整 CLI 安裝、整個 Agent 的取消、產品 PostgreSQL 投影或生產 outbox。 |
| **另一端工具相容檢查** | Claude Code 2.1.332 的 `--help`：「`--include-hook-events` … only works with `--output-format=stream-json`」 | 有候選 hook 事件通道；未做 Claude 模型試跑，欄位粒度及能否可靠標識 Skill 仍未知。僅靠 session 或 tool event 不給 `runtime_observed`。 |

資料最小化：`agent-live.jsonl` 是從 CLI JSONL 當場選取的原生事件欄位，不是完整 transcript。沒有保存 prompt、模型回覆、帳號、憑證、原始業務輸出或私有服務位址。`replay-receipts.jsonl` 是測試端依重播結果產生的配對記錄，`replay-boundary.jsonl` 是觀察器自己的原始事件。連線使用 loopback HTTP 僅供合成 fixture，不是正式環境 TLS、認證來源或 server-verified actor 的驗收。試驗沒有連接 SkillHub 正式資料庫或 Run 服務。

**限額內的修正與複驗。** 初版 live 將 journal 放在 workspace 外指定的交付目錄；新版本在隔離 profile 同一臨時根的 workspace 外收件，結束後才輸出最小證據，並驗證 12 筆步驟、兩次根回執、版本與 parent。使用無推論 app-server 在該配置重播兩輪通過。實際 live 工具錯誤類別初版未保留；新投影會保留 `toolStatus/toolError`（若 CLI 提供），不留錯誤原文。單次 W1 live 試跑已使用，不以額外模型請求或更寬 sandbox 來宣稱成功。下次受控試跑的通過條件是**同一 live turn**的原生 call、不可變步驟起訖、來源主體及回執可配對；上一輪 ID 不可沿用。

**獨立 GPT 反向檢查與修正。** 初審對 `5b289fb01eb1a364ce92f98ae5b775ae90280ede` 判定 W1-A 規格 pass、W1-C 雙棧 pass、W1-B 與 W2 no-go。審查者實際重跑 strict validate、CLI 重播、傳輸與雙棧測試，並用單欄位變異證明原驗證器會誤判。修正版改動限 PoC，沒有新增模型推論：

| 原發現 | 變更與可重現證據 |
|---|---|
| P1：無可信來源／主體仍可能合格 | 受控 fixture 啟動時由主控指派一次性 trial UUID，observer 自身設定唯一 source、服務 principal 與 server；工具參數不能指定它們。比對原生 MCP server、兩個不同 item、當次根收據與所有 journal 的綁定。這是測試服務身分，不是經 Hub 驗證的正式帳號。見 [啟動綁定](evidence/replay-launch.json)。 |
| P1：工具傳輸失敗或根版本錯誤仍可能合格 | 工具傳輸必須明確 `completed`；樣本業務可為 `failed`。Workflow 摘要固定依賴 manifest 和 runner 程式碼，各層核對固定 revision。[12 組單變量反例](evidence/verifier-regressions.json) 全部拒絕，另有錯誤 server 名稱的原生事件過濾及合法負樣本控制。 |
| P2：中斷測試未讀回真正 journal | 在另一份固定指紋的合成 classifier 程序內發出 ready；觀察器已落盤 start 後才中斷該試驗子群組，**從同一 journal 讀回 3 個有 parent 的 start、0 個 terminal**。原始列在 [transport.json](evidence/transport.json)。實際 SkillHub CLI 安裝流程本輪未跑。 |

原 live 檔仍是 R1 查核的同一份，沒有回填新欄位。修正後的 source/principal、版本及中斷實證均屬 **無推論重播或合成試驗**。另以無推論方式在初版外置 journal 路徑重測也能收件，因此路徑差異不是已證實的 live 根因。稽核時可從 R1 SHA 取得原始弱驗證器及當時 replay，再對照新版的失敗斷言。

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
python3 -B runtime/verifier_test.py "$out/replay"
python3 -B runtime/transport_test.py "$out/transport.json"
python3 -B isolation/verify.py --isolated-trial "$out/isolation.json"
```

離線重播**不會**重現 Agent 在 live turn 的決策。另一次 live 試驗使用 `runtime/trial.py --subscription-trial <新輸出目錄>`，必須有新的試跑批額，先查訂閱窗口與零追加費用，不應納入自動 CI。

## 初審時的後續波次與待決策（當時 live 證據不足）

1. W1-A 可供技術評審；W1-C 已證明隔離樣板。W1-B 的 live 端到端仍缺證。建議只核准一次同配置的修正後 live 複驗；若仍無可信收據，記錄確切錯誤類別，回到 adapter 設計，不放寬權限或改用其他付費 Provider。
2. 只有觀測門檻通過、G1.5 人驗且介面凍結後才開 W2（T02、T04）。T03 依賴 T02；T06 依賴 T02＋T04；T05 依賴 T03＋T04；T07 依賴 T03＋T05＋T06。不得把 checker 的 `ready` 當放行。AC01–20 皆非本輪產品通過項目。
3. 需明確企業授權的來源主體與 namespace 映射、時間／容量／保留政策、停用版本的晚到終結授權等，依 design 留待對應關卡。所有 fixture 與證據只使用合成資料，尚無正式員工採集或部署。

### G1.5 追加的一次真實試跑：仍不放行 W2

經單次授權，以受獨立複驗的 `45134e1053bb98d81dceb0a4d6f8cd109db5d5c4` 原樣執行 `runtime/trial.py --subscription-trial`。一次 Codex `exec`、一個完成的 turn；沒有重試。兩個樣本的 pin 與原 fixture 一致。[原生工具事件](evidence/live-r2/codex-events.jsonl) 和 [傳輸分類](evidence/live-r2/transport-summary.json) 顯示：

| 輸入 | 工具傳輸 | 步驟收據 | 業務結果 |
|---|---|---|---|
| `sample-ok` | `w1fixture`，`in_progress → failed`，`toolError=true` | 無 | 未知 |
| `sample-invalid` | `w1fixture`，`in_progress → failed`，`toolError=true` | 無 | 未知（不能算作「預期失敗」通過） |

兩次工具錯誤均歸類為 `approval`：當次錯誤含 approval 字樣，沒有返回工具內容；未保留錯誤正文。這個分類不證明是哪一條設定造成，也不等於使用者在畫面拒絕。Codex CLI 雖退出 0，外層 `verify_receipts` 因沒有 boundary journal 正確拒絕。當次 launch 與 pins 只證明試跑配置；不能拿前一次回放的 12 筆步驟來補證。此次收據數為 0，W1-B 的同次 live 門檻仍未達。建議先在無推論條件下釐清受控工具的核准流程，不再照原樣重跑，不變更實際全域權限。

### W1-B 工具核准對照（離線，不計入 AC08）

用本機 Codex 0.172.0 的 `exec` 走正常工具核准流程。Responses 的對端是只回固定測試資料的 loopback HTTP server，依序要求兩個樣本並結束；沒有模型或帳戶。每組有獨立的臨時 `HOME`、`CODEX_HOME` 及工作目錄。macOS 網路規則將 CLI 的 IP 出站限於該 loopback 埠；`-a never`、唯讀工作區、MCP server、工具白名單及實際 `observer.py` 均固定。只改臨時設定中**哪一個工具名稱**有明確核准。這與先前直接呼叫 app-server 重播不同：對照組必須能重現核准拒絕。

| 臨時工具設定 | `sample-ok` | `sample-invalid` | 邊界證據 |
|---|---|---|---|
| 不設定工具核准 | 核准被拒 | 核准被拒 | 無 journal、0 收據 |
| 核准無關的測試工具名 | 核准被拒 | 核准被拒 | 無 journal、0 收據 |
| 只核准 `w1fixture.run_pinned_sample` | 傳輸完成、業務成功 | 傳輸完成、業務失敗 | 2 筆根收據、12 筆步驟事件；版本、主體、父子與當次啟動均通過既有驗證器 |

兩次完整對照結果一致。前兩組都命中 0.172.0 的拒絕訊息 `MCP tool call requires approval, but approval policy is never`；與[該版本的拒絕分支](https://github.com/openai/codex/blob/rust-v0.172.0/codex-rs/core/src/mcp_tool_call.rs#L1923-L1930)及之前 live 留下的錯誤分類一致。工具在 `enabled_tools` 中只代表可被選到，不等於獲准執行。PStack *prove-it-works* 的判準在此是「拒絕時無步驟、核准時有當次可驗收據」，不是只看 exit code。

從本目錄在 macOS 執行 `python3 -B runtime/approval_test.py "$(mktemp -d)/approval.json"`。見[腳本](runtime/approval_test.py)及[三組原始證據](evidence/approval-offline.json)。離線結果支持**值得再試一次，但不要沿用原設定**：下一次如獲授權，僅在該次臨時 profile 對這個固定工具設定 `approval_mode="approve"`，保留原有 sandbox、工具白名單與 scope。仍須以真實 Codex turn 核對兩個根收據。本輪未變更 live runner 或全域政策，也未授權 W2。
