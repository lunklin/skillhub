# 站內版本更新

訪客可從首頁頁尾前往站內版本更新，也能直接開啟網址。

## Sub-features

- `release-notes` 驗證桌面鍵盤與手機點按、直接 URL、重新整理，以及無公告時的空白狀態。

## How to get to it (user POV)

- 開啟首頁 `/`，找到頁尾的 `Release notes`。桌面可用 Tab 對焦後按 Enter，手機可直接點按。
- 或直接開啟 `/release-notes`。

## Driving it with Playwright

前置條件為 Doctor 通過，且 checkout 仍使用空白站內公告資料。可用匿名瀏覽器會話。

- 從倉庫根目錄執行 `"$verify" drive "$run_id" release-notes`。 [release-notes.spec.ts](../../../../web/e2e/release-notes.spec.ts) 應通過桌面和手機兩個用例。
- 從頁尾操作後，URL 應為 `/release-notes`，看得到 `Release notes` 和 `No release announcements yet`。直接開啟、重新整理後結果相同，頁面沒有公告 article，頁面寬度沒有超過視窗。

## Gotchas

- 這是站內公告頁。功能地圖的空白狀態斷言對應 [PR #62](https://github.com/lunklin/skillhub/pull/62) 的既有 spec。
