# Phase 1 Issue 驗收與關閉紀錄

盤點基線為 2026-12-01 的 [main a4ad2fe8](https://github.com/lunklin/skillhub/commit/a4ad2fe87b3faab71475bbb69e8e0400e541ce5a)。原交付 PR 和核對的版本如下。

| 交付波次 | 關聯 Issue | 驗收與結案結果 |
| --- | --- | --- |
| W3 T03 | [#16 固定版本關係、Workflow／Contract 與版本治理](https://github.com/lunklin/skillhub/issues/16) | 已隨 [PR #18](https://github.com/lunklin/skillhub/pull/18) 合併，隔離預覽及產品人驗通過後結案。T03 的核准與固定版本契約是 T05 的前置。 |
| W3 T06 | [#17 Run 查詢、L2 回饋、來源管理與兩頁互查](https://github.com/lunklin/skillhub/issues/17) | 已隨 [PR #18](https://github.com/lunklin/skillhub/pull/18) 合併，與 T03 使用同一候選完成隔離預覽及產品人驗後結案。T06 是 T07 的前置。 |
| 需求基線 | [#7 Phase 1 PRD 與三階段路線](https://github.com/lunklin/skillhub/issues/7) | 文件驗收完成。正式交付 [PR #10](https://github.com/lunklin/skillhub/pull/10) 已合併，需求基線為 `2f908c66`。兩份 v1.0 文件與被取代且已關閉的 [PR #8](https://github.com/lunklin/skillhub/pull/8) 逐檔一致。該文件包的 [CI](https://github.com/lunklin/skillhub/actions/runs/46335409898) 成功。 |
| W1 | [#11 W1 OpenSpec 與 G1.5 可行性](https://github.com/lunklin/skillhub/issues/11) | 規格、受控 Runtime 合成試跑與環境隔離已驗收。[G1.5 人驗通過](https://github.com/lunklin/skillhub/issues/11#issuecomment-7269899338) 後合併 [PR #12](https://github.com/lunklin/skillhub/pull/12)。重跑 strict OpenSpec 與封存收據驗證，兩筆同次根收據及 12 筆步驟事件均通過。[W1 報告與重現](./README.md) |
| W2 T02 | [#13 W2 統一 AI 資產目錄與治理登錄](https://github.com/lunklin/skillhub/issues/13) | A01–03 已驗收。2026-11-30 產品負責人完成人驗並授權合併 [PR #15](https://github.com/lunklin/skillhub/pull/15)。候選 `c7414b4c` 與合併版 `00f06eb9` 內容一致。受權目錄、固定版本及登錄證據見 PR，該版 [PR Tests 與 PostgreSQL 16／17](https://github.com/lunklin/skillhub/actions/runs/46428302309) 及 [E2E](https://github.com/lunklin/skillhub/actions/runs/46428319184) 通過。 |
| W2 T04 | [#14 W2 受控 Run Event 收件、投影與來源治理](https://github.com/lunklin/skillhub/issues/14) | W2 服務端收件與投影已驗收。沿用 [PR #15](https://github.com/lunklin/skillhub/pull/15) 同版人驗與 CI，核對專用來源裁權、耐久收據、重送、撤銷和隔離驗證。正式部署依 2026-11-30 決策暫緩。 |

[#7、#11、#13、#14 隨 PR #19 合併而關閉](https://github.com/lunklin/skillhub/pull/19)。Phase 1 的工作包與正式候選關卡見[驗收矩陣](../tasks.md)。

## W3 驗收結果

[PR #18](https://github.com/lunklin/skillhub/pull/18) 的最終提交 `ce8c031a` 與[合併提交 `a4ad2fe8`](https://github.com/lunklin/skillhub/commit/a4ad2fe87b3faab71475bbb69e8e0400e541ce5a) 的 Git tree 同為 `6b009043171c3717e27b8c4765fb12467977f317`。本機複驗與隔離預覽均使用該產品版本。

- GitHub 對 W3 最終版的 Actions 派發回傳 HTTP 422，訊息為倉庫已停用 Actions。倉庫權限 API 顯示 `enabled: true`，停用原因尚未確認。[PR #18 檢查頁](https://github.com/lunklin/skillhub/pull/18/checks)
- 較早候選 `60b17a58` 的 [E2E](https://github.com/lunklin/skillhub/actions/runs/46537266553) 及 [PostgreSQL 16](https://github.com/lunklin/skillhub/actions/runs/46537266283/job/142266559460) 通過。[PostgreSQL 17](https://github.com/lunklin/skillhub/actions/runs/46537266283/job/142266559526) 首次失敗，重跑仍在排隊。
- Mac mini 本機複驗中，PostgreSQL 16、17 各通過 3,398 項後端測試，30 項跳過，零失敗。Node 22、24 各通過 2,018 項測試並完成建置。Node 22 初次有一項等待逾時，定向與全套重跑均通過。Chromium E2E 有 188 項通過（其中 1 項重試通過）及 3 項依條件跳過。
- 隔離 Tailnet HTTPS 預覽使用合成帳號與資料。瀏覽器驗證涵蓋登入、固定版本與舊 Run 互查，以及受限角色的查閱結果。同版 HTTP 整合驗證涵蓋 L2 回饋。產品負責人於 2026-12-02（UTC+8）確認 W3 驗收通過，接受同版本機結果作為本次 GitHub CI 的替代依據。[#16](https://github.com/lunklin/skillhub/issues/16) 與 [#17](https://github.com/lunklin/skillhub/issues/17) 已依指示標為完成並關閉。GitHub Actions 同版驗證仍缺結果。
- 2026-12-02 00:44（UTC+8）依指示關閉 Tailnet 預覽，讀回確認 HTTPS 與本機入口已停止。已清理該次隔離容器、網路、驗收資料卷及合成帳號，留存脫敏驗收證據。正式部署暫緩。

### 人工操作參考

使用隔離環境的合成帳號與資料。測試資料需包含兩個共用同一固定子 Skill 版本的 Workflow、一個 Contract、一個舊版 Run、可處理 L2 回饋的負責人、一個憑證可撤銷的合成來源，以及一位受限帳號。

1. **#16 資產目錄。** 登入可維護及審核的帳號，進入 `/dashboard/assets`，打開 Workflow 的精確版本。確認依賴指向同一子 Skill 版本，Contract 可追溯，反向影響列出有權查看的 Workflow。
2. **#16 版本核准。** 送審並核准一個合成新版本，查看版本差異和歷史。再嘗試核准含失效必要關係的候選，確認核准指標與舊版關係保持原值。用受限帳號打開相同的歷史或影響入口，核對可見範圍。
3. **#17 Run 與歷史。** 從資產精確版本進入 `/dashboard/runs`，核對預填版號、UTC 期間篩選、根和子 Run 計數、未知涵蓋率與零分母顯示。打開舊 Run 的時間線和版本連結，確認返回當時的版本。
4. **#17 回饋與來源。** 在合成 Run 留下一筆脫敏 L2 回饋，由指定負責人更新處理狀態，重載後核對狀態及版號。以受限帳號核對查詢拒絕。撤銷合成來源憑證後，確認新事件遭拒，且已提交的 Run 仍可由具查詢權限的帳號讀取。

[CHEERY CI/CD 的現有驗收](https://github.com/lunklin/cheery-cicd-infrastructure/blob/main/docs/ACCEPTANCE.md)涵蓋合成靜態試點。SkillHub 的隔離環境另依 [W1 樣板](./README.md#w1-c--隔離與復原)及持續使用的本機驗證流程處理。

## W4 驗收結果

2026-12-02（UTC+8）完成 Web、REST、CLI 與 MCP 的同主體一致性驗收。一次真實 Codex CLI 合成試點讀回 12 筆唯一收據、6 筆固定版本 Run 及 2 筆根工作。Claude Code 完成本機離線相容性驗證。此項為本機技術驗收，[T05 #20](https://github.com/lunklin/skillhub/issues/20) 持續追蹤交付。[W4 驗收紀錄](./t05/README.md)
