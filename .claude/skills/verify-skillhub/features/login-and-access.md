# 登入與權限

使用者建立本地帳號後，可以在新的瀏覽器會話登入並返回原本要看的頁面。匿名開啟受保護頁面時，會跳到登入並保留原本目的地。

## Sub-features

- `login` 驗證註冊、密碼登入及返回 Token 頁面。
- `anonymous` 驗證匿名造訪 Dashboard 或命名空間工作區時的登入跳轉。

## How to get to it (user POV)

- 開啟 `/register`，填寫 Username、Email 和 Password，按 `Register & Login`。
- 在全新瀏覽器會話開啟 `/login?returnTo=%2Fdashboard%2Ftokens`，用剛建立的測試帳號按 `Login`。
- 未登入時直接開啟 `/dashboard` 或 `/space/team-alpha`。

## Driving it with Playwright

前置條件為 Doctor 通過，且隔離環境允許本地註冊和密碼登入。命令從倉庫根目錄執行。

- 執行 `"$verify" drive "$run_id" login`。 [auth-entry.spec.ts](../../../../web/e2e/auth-entry.spec.ts) 中選中的真實登入案例會看到註冊後回首頁，從新的瀏覽器頁面登入後到達 `/dashboard/tokens`，並核對會話查詢從 `401` 變為 `200`。未指定目的地的登入回到首頁。
- 執行 `"$verify" drive "$run_id" anonymous`。 [route-guard.spec.ts](../../../../web/e2e/route-guard.spec.ts) 的匿名案例應分別到達 `/login?returnTo=%2Fdashboard` 和 `/login?returnTo=%2Fspace%2Fteam-alpha`。
- 若改動涉及發布、治理、審核或管理員頁面的匿名入口，另依 [protected-routes.spec.ts](../../../../web/e2e/protected-routes.spec.ts) 驗證這些頁面的登入跳轉。

## Gotchas

- 真實登入案例需要 `SKILLHUB_RUNTIME_E2E=1`。看到 skipped 時，失敗原因是用例沒有執行。
- `login` 建立一個隨機測試帳號及其會話。這些資料隨本次隔離環境移除。
- [role-access-control.spec.ts](../../../../web/e2e/role-access-control.spec.ts) 是角色路由的既有參考。它比較寫死的 `http://localhost:3000`，在替代埠應用實際 Web URL 核對離開受限路由的結果。
