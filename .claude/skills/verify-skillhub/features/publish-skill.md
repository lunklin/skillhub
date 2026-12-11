# 發布 Skill

使用者從發布頁上傳一個 ZIP，核對確認畫面並提交，再從我的技能查到剛新增的版本。

## Sub-features

- `publish` 驗證選擇可寫命名空間、上傳、二次確認與發布後的列表結果。

## How to get to it (user POV)

- 登入後進入 `/dashboard/publish`。在 `Publish Skill` 頁面選擇命名空間並上傳 ZIP。
- 按 `Next: confirm`，核對對話框顯示的 `@namespace/skill`，再按 `Confirm Publish`。
- 進入 `/dashboard/skills` 的 `My Skills`，查看剛發布的項目。

## Driving it with Playwright

前置條件為 Doctor 通過，執行端有 `zip`。使用本次 worker 帳號和可寫命名空間。

- 從倉庫根目錄執行 `"$verify" drive "$run_id" publish`。
- [publish-flow-ui.spec.ts](../../../../web/e2e/publish-flow-ui.spec.ts) 透過 [session helper](../../../../web/e2e/helpers/session.ts) 驗證本地會話，再用 [test-data-builder](../../../../web/e2e/helpers/test-data-builder.ts) 取得可寫命名空間並建立測試 ZIP。
- 發布請求需回傳 HTTP `200`、應用狀態 `0` 和所選命名空間。`My Skills` 需出現本次生成的名稱、命名空間與回傳的版本。

## Gotchas

- 表單有 ZIP 和資料夾兩個輸入。這個案例使用 ZIP 輸入。成功斷言在提交確認後及我的技能列表。
- Helper 會嘗試封存自己建立的命名空間並刪除暫存 ZIP。UI 發布的 Skill 沒有加入 helper 的逐筆刪除清單，由本次專案的資料卷清理。
- 若沒有可寫的測試命名空間，記錄失敗並執行 Cleanup。
