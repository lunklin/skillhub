---
name: verify-skillhub
description: 驗證 SkillHub Web 的登入與權限、Skill 發布或版本更新頁時，從空白資料啟動隔離環境，走真實 Playwright 使用者流程並留下證據。
---

# 驗證 SkillHub Web

從倉庫根目錄執行。先讀[功能地圖](./features/README.md)，挑出被影響的使用者路徑。每次使用新的 RUN_ID，啟動後無論結果如何都執行 Cleanup。

## Launch

使用本機 Unix socket Docker、支援 `!reset` 和 `!override` 的 Compose 2.24.4 以上、Git、Bash、Python 3、curl 和 lsof。Python 使用標準函式庫取得本機操作鎖，讓退出後可重試。瀏覽器端使用倉庫支援的 Node 22.13+ 或 Node 24，以及 [web/package.json](../../../web/package.json) 指定的 pnpm。使用既有版本管理器切換目前 shell，或以一次性 npm 子程序使用指定版本。應用的 Java 與 Node 建置在倉庫的 Dockerfile 中完成。

```sh
run_id=$(date -u +%Y%m%d%H%M%S)-$$
verify=.claude/skills/verify-skillhub/verify.sh
"$verify" launch "$run_id" 23163
```

Launch 沿用 [Makefile](../../../Makefile) 的 staging 啟動順序，先等 PostgreSQL、Redis、MinIO 和 scanner 健康，再等後端和 Web。Spring Boot 對空白 PostgreSQL 資料卷執行 Flyway 遷移。此 Skill 的 [Compose 覆寫](./compose.verify.yml) 使用倉庫的 [server](../../../server/Dockerfile) 和 [web](../../../web/Dockerfile) Dockerfile。

專案名稱為 `skillhub-verify-<run-id>`，PostgreSQL 和 MinIO 使用該專案新建的資料卷。只有 Web 發布到 `127.0.0.1`。建置前以 Docker 唯一容器名稱保留 run ID，並在本次工作樹記錄容器 ID。保留容器不會啟動。另一工作樹用同一個 Docker daemon 和 run ID 啟動時會被拒絕。埠有衝突時另選空閒埠，run ID 有衝突時另選新 ID。

Compose 使用空 env 檔與受控環境。Launch 發現 `web/.env*` 時會拒絕建置，僅允許 `.env.example` 與 `.env.*.example` 範例檔。若已有本機設定，請從乾淨的工作樹執行。本地註冊和密碼登入使用 E2E 測試帳號。

## Doctor

```sh
"$verify" doctor "$run_id"
```

通過條件是目前 checkout SHA、前後端 image、Web 埠與本次啟動資料一致，兩個容器皆健康，而且同一 Web URL 的 `/nginx-health` 可達、`/api/v1/auth/me` 在匿名請求下回傳 `401`。後端容器的健康檢查使用 `/actuator/health`。Doctor 對服務唯讀，成功時會在報告追加一行。實際登入與權限以 Drive 驗證。

## Drive

先用支援的 Node 及 pnpm 準備瀏覽器工具。

```sh
node --version
pnpm --version
make web-deps
(cd web && pnpm exec playwright install chromium)
```

若目前 shell 未提供專案版本，用以下方式準備依賴，並以同樣的 npm 前綴執行每條 Drive 或負例指令。

```sh
npm exec --yes --package=node@22 --package=pnpm@10.33.0 -- \
  bash -c 'node --version && pnpm --version && make web-deps && cd web && pnpm exec playwright install chromium'
npm exec --yes --package=node@22 --package=pnpm@10.33.0 -- "$verify" drive "$run_id" login
```

依[功能地圖](./features/README.md)選 `login`、`anonymous`、`publish` 或 `release-notes`。以下示範登入及匿名守門。

```sh
"$verify" drive "$run_id" login
"$verify" drive "$run_id" anonymous
```

實際跑的是既有 [Playwright 設定](../../../web/playwright.config.ts)和功能地圖指定的 spec。`PLAYWRIGHT_BASE_URL` 使用本次 Web 位址，跳過 Vite 自動啟動。`login` 設定 `SKILLHUB_RUNTIME_E2E=1`，必須取得 **1 passed、0 skipped**。任何 skipped、failed、flaky、用例數量不符或 Playwright 非零退出，一律判定失敗。`release-notes` 應有桌面和手機共兩項通過。

檢查失敗判定時，擷取本次負例的退出碼與觀察結果。

```sh
negative_status=0
negative_output=$("$verify" negative "$run_id") || negative_status=$?
printf '%s\n' "$negative_output"
test "$negative_status" -eq 1 &&
  printf '%s\n' "$negative_output" | grep -Fq '負例退出碼 1。判定失敗，缺少登入會話。'
```

負例用全新瀏覽器 context 開啟 `/dashboard`，故意期望能開啟 Dashboard。退出碼 `1` 專用於已觀察到登入跳轉，而且匿名會話查詢回傳 `401`。若匿名畫面顯示 Dashboard，負例命令回傳 `0`，上面的負例驗收會失敗。Doctor、Docker、瀏覽器啟動或導航故障，以及其他無法判定的結果，都回傳 `2`。

## Evidence

證據在 `.dev/verification/<run-id>/report.md`。補記實際使用的 Node、pnpm 取得方式與版本，以及功能地圖中的哪些使用者結果已由本次執行驗到。報告保留 Git SHA、匿名狀態碼、Playwright 案例、計數、退出碼和清理讀回。只記錄選定欄位與已知路徑，避免把原始 Playwright JSON、HTTP 標頭、瀏覽器狀態、trace 或含敏感輸入的截圖放進報告。

Playwright 的臨時設定、失敗時供本次診斷的原始輸出，以及負例 `negative.mjs` 都在 `.dev/verification-state/skillhub-verify-<run-id>/`。負例結束即移除腳本，Cleanup 移除整個本次暫存目錄。工作樹所有權和清理讀回另存於 `.dev/verification-runs/skillhub-verify-<run-id>/`，供失敗後續跑。這些路徑都位於 Git 忽略的 `.dev/`，且在應用的 Docker 建置目錄外。

交付前搜尋報告中的敏感值格式，預期 grep 沒有符合項目且回傳 `1`。回傳 `0` 時先移除敏感輸出再分享。回傳大於 `1` 時先排除檢查錯誤。

```sh
grep -RniE '(^|[[:space:]])(set-cookie|cookie|authorization|x-csrf-token|x-xsrf-token)[[:space:]]*:|(password|sessionid|jsessionid|session|csrf|xsrf-token)[[:space:]]*[=:][[:space:]]*[^[:space:]]+' \
  ".dev/verification/$run_id"
```

## Cleanup

```sh
"$verify" cleanup "$run_id"
test -s ".dev/verification/$run_id/report.md"
```

Cleanup 核對 Docker daemon、run ID 保留容器與工作樹，再以同一組 Compose 檔案執行 `down --volumes`。確認容器、網路、資料卷、專用 image 標籤和暫存都已移除後，才釋放保留容器。保留 Docker build cache 及共用基礎 image。

任何資源盤點或移除失敗，Cleanup 都會回傳非零。排除故障後，從原工作樹以相同 run ID 重跑 Cleanup。所有權和已完成的清理讀回會保留，其他工作樹無法接手。最後比對使用 3000、8080、18080 的其他容器。若有差異，Cleanup 回傳非零，本次資源和暫存仍已清理。確認報告仍可讀。

## Helpers

- [verify.sh](./verify.sh) 提供 `launch`、`doctor`、`drive`、`negative`、`cleanup`。以上各節列出實際用法。
- 修改 `verify.sh` 後必須從倉庫根目錄執行 `bash .claude/skills/verify-skillhub/selftest.sh`。[離線自測](./selftest.sh) 使用暫存副本及 Docker 替身，無需啟動 Docker。可以加上一個 `verify.sh` 的檔案路徑，對照舊版的行為。
- 既有 [session helper](../../../web/e2e/helpers/session.ts) 建立 E2E worker 會話，[test-data-builder](../../../web/e2e/helpers/test-data-builder.ts) 負責發布測試的資料準備。`login` 選中的 spec 本身透過頁面註冊與登入。
- [Smoke 設定](../../../web/playwright.smoke.config.ts) 對應 `make test-e2e-smoke-frontend`。完整 E2E 與 Smoke 依[測試規範](../../../.trellis/spec/testing/e2e.md)選用。兩者含其他可寫或歷史 UI 夾具，執行前須核對適用環境。

新對話讀回提示，可直接貼給 Claude 或 Codex。

> 在 SkillHub 的 PR checkout，從 `AGENTS.md` 或測試索引找到 `verify-skillhub`，讀回正本路徑和功能地圖。依正本執行 Launch、Doctor 和 Cleanup，回報實際命令、Compose project、就緒結果及清理結果。若 Skill 選單未列出它，沿倉庫文件連結開啟同一份正本並記錄入口差異。
