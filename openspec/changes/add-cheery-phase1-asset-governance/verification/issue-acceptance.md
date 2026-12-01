# Phase 1 Issue 驗收與關閉紀錄

盤點基線為 2026-12-01 的 [main a4ad2fe8](https://github.com/lunklin/skillhub/commit/a4ad2fe87b3faab71475bbb69e8e0400e541ce5a)。原交付 PR 和核對的版本如下。

| 處理順序 | 開放 Issue | 核對結果與關閉條件 |
| --- | --- | --- |
| 1 | [#16 固定版本關係、Workflow／Contract 與版本治理](https://github.com/lunklin/skillhub/issues/16) | 高優先。T03 的核准與固定版本契約是 T05 的前置。已隨 [PR #18](https://github.com/lunklin/skillhub/pull/18) 合併。依下方步驟補齊隔離預覽及產品人驗，再關閉。 |
| 2 | [#17 Run 查詢、L2 回饋、來源管理與兩頁互查](https://github.com/lunklin/skillhub/issues/17) | 高優先。T06 和 T03 的精確版本歷史在同一 W3 候選驗收，T06 是 T07 的前置。已隨 [PR #18](https://github.com/lunklin/skillhub/pull/18) 合併。依下方步驟補齊隔離預覽及產品人驗，再關閉。 |
| 3 | [#7 Phase 1 PRD 與三階段路線](https://github.com/lunklin/skillhub/issues/7) | 文件驗收可結案。正式交付 [PR #10](https://github.com/lunklin/skillhub/pull/10) 已合併，需求基線為 `2f908c66`。兩份 v1.0 文件與被取代的 [PR #8](https://github.com/lunklin/skillhub/pull/8) 逐檔一致。該文件包的 [CI](https://github.com/lunklin/skillhub/actions/runs/46335409898) 成功。 |
| 4 | [#11 W1 OpenSpec 與 G1.5 可行性](https://github.com/lunklin/skillhub/issues/11) | 規格、受控 Runtime 合成試跑與環境隔離可結案。[G1.5 人驗通過](https://github.com/lunklin/skillhub/issues/11#issuecomment-7269899338) 後合併 [PR #12](https://github.com/lunklin/skillhub/pull/12)。重跑 strict OpenSpec 與封存收據驗證，兩筆同次根收據及 12 筆步驟事件均通過。[W1 報告與重現](./README.md) |
| 5 | [#13 W2 統一 AI 資產目錄與治理登錄](https://github.com/lunklin/skillhub/issues/13) | A01–03 可結案。2026-11-30 產品負責人完成人驗並授權合併 [PR #15](https://github.com/lunklin/skillhub/pull/15)。候選 `c7414b4c` 與合併版 `00f06eb9` 內容一致。受權目錄、固定版本及登錄證據見 PR，該版 [PR Tests 與 PostgreSQL 16／17](https://github.com/lunklin/skillhub/actions/runs/46428302309) 及 [E2E](https://github.com/lunklin/skillhub/actions/runs/46428319184) 通過。 |
| 6 | [#14 W2 受控 Run Event 收件、投影與來源治理](https://github.com/lunklin/skillhub/issues/14) | W2 服務端收件與投影可結案。沿用 [PR #15](https://github.com/lunklin/skillhub/pull/15) 同版人驗與 CI，核對專用來源裁權、耐久收據、重送、撤銷和隔離驗證。正式部署依 2026-11-30 決策暫緩。 |

四張可結案的 Issue 隨本紀錄的 PR 審核、合併後關閉。Phase 1 仍需依[工作包與驗收矩陣](../tasks.md)完成 W3 人驗、T05 介接與真實產品試點，以及 T07 整合、升級與回滾驗收。

## W3 驗收入口

PR #18 的最終提交 `ce8c031a` 與合併提交 `a4ad2fe8` 的 Git tree 相同。2026-12-01 的合併授權採用本機驗證，Tailnet 預覽及 W3 產品人驗仍待完成。

- GitHub 對 W3 最終版的 Actions 派發回傳 HTTP 422，訊息為倉庫已停用 Actions。倉庫權限 API 顯示 `enabled: true`，停用原因尚未確認。[PR #18 檢查頁](https://github.com/lunklin/skillhub/pull/18/checks)
- 較早候選 `60b17a58` 的 [E2E](https://github.com/lunklin/skillhub/actions/runs/46537266553) 及 [PostgreSQL 16](https://github.com/lunklin/skillhub/actions/runs/46537266283/job/142266559460) 通過。[PostgreSQL 17](https://github.com/lunklin/skillhub/actions/runs/46537266283/job/142266559526) 首次失敗，重跑仍在排隊。
- 合併提交的 Mac mini 複跑中，Node 24 的 2,018 項測試通過。Node 22 首次有一項資產目錄路由的等待斷言失敗，定向與全套重跑均通過。前端結果隨本機 PostgreSQL 16／17 和瀏覽器測試的結果一併核對。
- 預覽門檻為 W3 同版的 GitHub CI 和 PostgreSQL 16／17 通過。若 GitHub 仍無法派發，須由產品負責人明確批准本機同版 CI 作為這次的替代門檻。通過門檻後，以合成資料驗證隔離預覽登入、版本及下列步驟，將網址與證據回填 #16、#17。

### 人工操作

使用隔離環境的合成帳號與資料。測試資料需包含兩個共用同一固定子 Skill 版本的 Workflow、一個 Contract、一個舊版 Run、可處理 L2 回饋的負責人、一個憑證可撤銷的合成來源，以及一位受限帳號。

1. **#16 資產目錄。** 登入可維護及審核的帳號，進入 `/dashboard/assets`，打開 Workflow 的精確版本。確認依賴指向同一子 Skill 版本，Contract 可追溯，反向影響列出有權查看的 Workflow。
2. **#16 版本核准。** 送審並核准一個合成新版本，查看版本差異和歷史。再嘗試核准含失效必要關係的候選，確認核准指標與舊版關係保持原值。用受限帳號打開相同的歷史或影響入口，核對可見範圍。
3. **#17 Run 與歷史。** 從資產精確版本進入 `/dashboard/runs`，核對預填版號、UTC 期間篩選、根和子 Run 計數、未知涵蓋率與零分母顯示。打開舊 Run 的時間線和版本連結，確認返回當時的版本。
4. **#17 回饋與來源。** 在合成 Run 留下一筆脫敏 L2 回饋，由指定負責人更新處理狀態，重載後核對狀態及版號。以受限帳號核對查詢拒絕。撤銷合成來源憑證後，確認新事件遭拒，且已提交的 Run 仍可由具查詢權限的帳號讀取。
5. 在各 Issue 留下驗收的 SHA、所用角色、結果及需修正的項目。#16、#17 均通過後回填 OpenSpec 的 W3 任務並關閉 Issue。若任一步不通過，保留該 Issue 及證據以追蹤修正。

[CHEERY CI/CD 的現有驗收](https://github.com/lunklin/cheery-cicd-infrastructure/blob/main/docs/ACCEPTANCE.md)涵蓋合成靜態試點。SkillHub 的隔離環境另依 [W1 樣板](./README.md#w1-c--隔離與復原)及持續使用的本機驗證流程處理。
