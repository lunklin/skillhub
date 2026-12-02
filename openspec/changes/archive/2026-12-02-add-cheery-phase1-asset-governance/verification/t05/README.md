# W4／T05 本機驗收

2026-12-02（UTC+8），在隔離的 SkillHub 上完成四端查詢一致性與一端真實合成 Agent 試點。工作分支為 `t05/governance-clients`，父提交為 `8b0fdc155426d12e3f2e624ae0db06dd45d31c1f`。Web 與伺服器沿用已驗證的 `a4ad2fe8` 產物，兩個原始碼目錄與父提交一致。CLI 與 MCP 使用本分支的同一份 Node 22 建置產物。產品資料庫為 PostgreSQL 16，Flyway 134，入口為隔離的本機 HTTPS。追蹤交付狀態見 [T05 #20](https://github.com/lunklin/skillhub/issues/20)。

## 四端一致性

| 場景 | 實際結果 |
| --- | --- |
| 目錄分頁 | 以同一合成身分的 Web session 與唯讀 PAT 比對 Chromium、REST、CLI JSON、MCP stdio。初驗兩頁共 26 筆（20 ＋ 6），建立一筆合成草稿後複驗兩頁共 27 筆（20 ＋ 7），並保存四端各自的回應雜湊。穩定資產識別、順序、總數及各頁欄位一致。比對時排除 `canDraft`、`canReview` 兩個操作提示欄位，因唯讀 PAT 沒有對應寫入 scope。 |
| 精確版本與關係 | 四端的歷史 Workflow 版本、固定版本依賴及歷史 Skill 的反向影響回應逐欄一致。Web 額外核對版號與各兩條關係的可見連結。 |
| 隱藏版本 | 受限身分查詢隱藏版本與不存在的版本，四端同樣顯示 `404 RESOURCE_UNAVAILABLE`。CLI 的 stdout 為空，MCP 回工具錯誤且無結構化資產。比對保留錯誤語意，略過每次請求各自的追蹤 ID。MCP 僅列出四個唯讀工具。 |
| 原 Registry 與執行計數 | 實際精確版解析、ZIP 下載、CLI 安裝與讀取，以及合成草稿建立與查詢前後，Run、工作數和成功率分母均為零。撤銷試點收件來源後，再驗舊 CLI 精確解析與既有 Run 查閱均可使用。 |

## 受控 Agent 試點

- Codex CLI `0.172.0` 完成一次真實 turn，只開放經核准的合成 MCP 工具。`sample-ok` 成功，`sample-invalid` 出現預期的業務失敗。透過 W1 的工具步驟觀測及 Registry 精確版資料核對 Workflow、入口 Skill 與分類 Skill 的指紋、起訖及根子關係。[W1 執行邊界](../README.md)
- 產品收件及 Run API 逐筆讀回 **12 個唯一收據、6 筆 Run、2 筆根工作**。成功率按符合證據條件的 6 筆 Run 計算，分母 6、成功 3、失敗 3。Run 由收件服務辨識為合成來源身分；Web 從舊 Run 回到 `1.0.0`，即使已核准最新版為 `2.0.0`。受限身分讀取同一 Run 得到 404。
- 暫停測試用 HTTPS 入口後，SQLite outbox 保留 12 筆。恢復入口後以另一個程序讀取同一佇列，模擬產品提交後遺失第一個回應。重新開啟佇列後，使用同一事件 ID 取得原始收據，再逐一核對並清除已確認的待送內容。容量、TTL 和收據不符另有定向測試。
- 撤銷後，實際收件回 401，未核發收據。另驗停用來源回 `SOURCE_DISABLED`。重新開啟 outbox 仍維持暫停。全域收件開關及撤銷與入站交易的競爭驗證留給 T07 固定候選。可信事件先送終結再送起始時，Run 從待對帳轉為成功。低證據回報的 2 個 Run 皆未增加可信工作或成功率分母。
- 實際服務拒絕錯版、偽造 actor、跨 Registry／namespace、舊查詢 PAT、重複序號、變更內容的重送、合成秘密格式及超限資料。中斷觀測只留下三筆起始，沒有終結，試點因此拒絕入列。
- Claude Code `2.1.332` 在封鎖外部網路時，以本機腳本回放測試 `PreToolUse`／`PostToolUse` 的 `tool_use_id` 配對，並辨識同一正例與業務失敗。其驗收範圍是 CLI、MCP 與 hooks 相容性，沒有對 Claude 進行遠端推論或產品收件。[Claude Code Hooks](https://code.claude.com/docs/en/hooks)
- 非實作者逐筆重算 W1 觀測、收據和產品時間線，並找出兩項重跑風險。現在首次投遞前就核對發證指紋，SQLite 原子保留一次 Agent 啟動資格。以同範圍的另一份有效憑證複驗，確認送出 HTTPS 前即拒絕。正確憑證在新合成來源成功對帳已保存的 12 筆事件，錯誤來源仍為零。這次複驗沿用已觀測事件，沒有新增模型推論。六項 outbox 測試通過。

## 重跑與證據

`pilot.py`、`outbox.py` 是單次合成試點的驗證工具。僅接受明確指定的 `127.0.0.1` TLS 入口、合成 Registry／namespace 和專用來源憑證。準備隔離產品的固定版本資料、新 outbox 和可信 CA。私有 fixture 需有 `refs`、`registryId`、`namespace`、`sourceId`，以及發證當下由指定來源憑證計算的 `sourceCredentialFingerprint`（`sha256:` 加上去除前後空白後的 token SHA-256）。`observe` 會發起一次真實 Codex turn，僅在另有試跑授權時使用。`drain` 只投遞已在 outbox 的事件，到期即停止補送。

```bash
tool=openspec/changes/archive/2026-12-02-add-cheery-phase1-asset-governance/verification/t05
python3 -B -m unittest discover -s "$tool" -p test_outbox.py -v
pilot=(python3 -B "$tool/pilot.py" --origin "$LAB_TLS_ORIGIN" --fixture "$LAB_FIXTURE" --outbox "$LAB_OUTBOX")
"${pilot[@]}" observe --authorized-synthetic-trial --evidence "$LAB_EVIDENCE"
"${pilot[@]}" drain --ca "$LAB_CA" --credential-file "$LAB_SOURCE_CREDENTIAL"
"${pilot[@]}" status
```

此 worktree 的 `.trellis/tasks/cheery-phase1-t05/evidence/` 保存脫敏的四端比對、工具與步驟記錄、事件、逐筆收據、Run 查詢及負例。`manifest.json` 登錄程式、建置產物及證據 SHA-256。真實試跑的程式指紋為 `abb4ef611e5f8c76e42248b0b4a27572a1f7ebcd26c6e9ab4f22ee5729948f8e`，修正憑證與單次啟動限制後的指紋為 `a40ebc1542309569f4070848c8d865ffa6d1436e9bcef5aa2b394c30c4a2ab1c`。測後已驗證本機 HTTPS 關閉、隔離容器與資料卷清除、原有 23 個運行中的容器維持運行。正式候選的 CI、完整 Registry 回歸、升級、還原及產品預覽人驗仍列於 T07。[OpenSpec 驗收矩陣](../../tasks.md)

本機重跑 `make test-cli` 共 1,059 項通過、零失敗。CLI lint、型別檢查與 OpenSpec strict validation 也已通過。

PR 覆核補上治理 CLI／MCP 的 Registry URL 驗證。含帳密、查詢或片段的 URL 會在讀取憑證和送出請求前遭拒，診斷省略原始 URL。修正後 18 項治理客戶端定向測試通過，包括三項新增的脫敏負例。
