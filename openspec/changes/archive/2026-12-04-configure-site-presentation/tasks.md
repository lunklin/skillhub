# Implementation tasks

- [x] Keep the original homepage and remove alternate homepage modes.
- [x] Implement persistent presentation settings using existing database, authorization, assets and version checks.
- [x] Preserve default appearance, independent marketplace and supported legacy settings.
- [x] Generate API types and validate the original configuration scope with source, HTTP and browser checks.
- [x] Revise the management design after human feedback: site information, homepage introduction and eight visibility switches only.
- [x] Keep the simplified form and V17 read-only draft preview. Preserve unexposed stored values on edit and reset.
- [x] Update bilingual operator instructions to match the simplified scope.
- [x] Complete focused component checks and independent review of the simplification.
- [x] Verify real save, reset, version-conflict recovery and responsive preview in the isolated environment.
- [x] Read back the merged delivery and retain an isolated preview for human acceptance.

## 2026-12-04 驗收

- [#1079](https://github.com/iflytek/skillhub/pull/1079) 已交付基本設定。後續 [V17](../2026-12-04-add-curated-homepage-recommendations/design.md#v17-系统配置整合) 確認唯讀草稿視窗，fork 的 [#6](https://github.com/lunklin/skillhub/pull/6) 保留 Cheery 首頁為預設並移除原始碼連結的編輯入口。已對齊 OpenSpec、操作手冊及四種語言的重設說明。預覽標題與頁首採同一個預設品牌。
- 以主線 `9243e597da7ced847c01992ac29ce9198255b615` 的 Server 與本次 Web 候選在隔離實例驗證。Chrome 桌面及 390 px 深色模式核對草稿內容、關閉回焦、儲存才公開、模組開關、真實 409 與保留輸入。重設確認後仍須儲存，已保存的隱藏文案和原始碼連結均保留。一般使用者的管理 API 請求遭拒。
- Java 定向 121 項及 Web 定向 168 項通過。Web 建置、範圍 lint、雙語文件站建置通過。獨立唯讀覆核核對 V17 與 fork 設定範圍，未發現阻礙本輪驗收的後端或授權問題。預覽僅供本機驗收。
- 使用者於 2026-12-04 確認此隔離 Preview 人工驗收通過。

## 2026-12-04 結案

第 5 項驗收及正式部署完成。PR #42 合併版 `a3ec0e41` 已在 Mac mini 驗證健康，Preview 已關閉。 [共同驗收紀錄](./acceptance.md) · [正式部署紀錄](./deployment.md)
