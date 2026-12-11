#!/usr/bin/env bash
set -euo pipefail
umask 077

fail() { printf '%s\n' "$*" >&2; exit 2; }

action=${1:-}
if [[ $action == doctor || $action == negative ]]; then
  set -E
  trap 'exit 2' ERR
fi

skill_dir=$(cd "$(dirname "$0")" && pwd -P)
cd "$skill_dir/../../.."
root=$(pwd -P)
run_id=${2:-}
[[ $action =~ ^(launch|doctor|drive|negative|cleanup)$ && $run_id =~ ^[a-z0-9][a-z0-9-]{0,39}$ ]] ||
  fail "用法為 $0 {launch|doctor|drive|negative|cleanup} RUN_ID [PORT|FEATURE]"
[[ -z ${DOCKER_HOST:-} ]] || fail '請使用明確的本機 Docker context。'

project=skillhub-verify-$run_id
reservation="$project-run-lock"
checkout_id=$(printf '%s' "$root" | git hash-object --stdin)
scratch="$root/.dev/verification-state/$project"
evidence="$root/.dev/verification/$run_id"
report="$evidence/report.md"
overlay="$skill_dir/compose.verify.yml"

report_line() { printf '%s\n' "$*" | tee -a "$report"; }

docker_local() {
  env -i "PATH=$PATH" "HOME=$HOME" "DOCKER_CONFIG=${DOCKER_CONFIG:-$HOME/.docker}" \
    "VERIFY_PROJECT=$project" "VERIFY_PORT=$port" docker --context "$context" "$@"
}

compose() {
  docker_local compose --env-file /dev/null --project-directory "$root" -p "$project" \
    -f docker-compose.yml -f docker-compose.staging.yml -f "$overlay" "$@"
}

image_tag() { printf 'skillhub-verify-%s:%s\n' "$1" "$project"; }

project_resources() {
  local filter="label=com.docker.compose.project=$project"
  docker_local ps -aq --filter "$filter"
  docker_local network ls -q --filter "$filter"
  docker_local volume ls -q --filter "$filter"
}

check_named_resources() {
  local mode=$1 resource kind name owner
  for resource in "network:${project}_default" "volume:${project}_postgres_data" "volume:${project}_minio_data"; do
    kind=${resource%%:*}
    name=${resource#*:}
    if owner=$(docker_local "$kind" inspect --format '{{index .Labels "com.docker.compose.project"}}' "$name" 2>/dev/null); then
      [[ $mode == cleanup && $owner == "$project" ]] ||
        fail "Docker 資源 $name 已存在，且無法確認本次執行可使用或清理。"
    fi
  done
}

neighbor_services() {
  docker_local ps --format '{{.ID}} {{.Names}} {{.Ports}}' |
    awk '$0 ~ /:(3000|8080|18080)->/' | LC_ALL=C sort
}

verify_local_context() {
  [[ $(docker_local context inspect "$context" --format '{{.Endpoints.docker.Host}}') == unix://* ]] ||
    fail '需要透過 Unix socket 連線的本機 Docker。'
}

check_web_env() {
  local env_file
  for env_file in "$root"/web/.env*; do
    [[ -e $env_file || -L $env_file ]] || continue
    case "${env_file##*/}" in
      .env.example|.env.*.example) ;;
      *) fail 'web/ 含本機 .env 檔案。請使用沒有這些檔案的工作樹建置。' ;;
    esac
  done
}

release_provisional_reservation() {
  if [[ -n ${lock_id:-} ]]; then docker_local container rm "$lock_id" >/dev/null; fi
  rm -r -- "$scratch"
}

release_local_operation() {
  if [[ -d $scratch/operation ]]; then rmdir -- "$scratch/operation"; fi
}

begin() {
  port=${3:-23163}
  [[ $port =~ ^[1-9][0-9]{3,4}$ ]] && (( port >= 1024 && port <= 65535 )) ||
    fail '請選擇 1024–65535 的本機埠。'
  context=$(docker context show)
  verify_local_context
  daemon=$(docker_local info --format '{{.ID}}')
  revision=$(git rev-parse HEAD)
  [[ ! -e $evidence && ! -L $evidence && ! -e $scratch && ! -L $scratch ]] ||
    fail '此 run ID 已存在，請改用新 ID。'
  check_web_env
  mkdir -p "$root/.dev/verification-state" "$root/.dev/verification"
  mkdir "$scratch"
  trap release_provisional_reservation EXIT
  mkdir "$scratch/operation"
  lock_id=$(docker_local container create --name "$reservation" \
    --label "skillhub.verify.checkout=$checkout_id" --network none --entrypoint /bin/true nginx:1.30.7-trixie) ||
    fail '無法保留此 Docker run ID。若另一工作樹已使用，請改用新 ID。'

  local resources service
  resources=$(project_resources)
  [[ -z $resources ]] || fail '此 Compose project 已存在，請改用新 ID。'
  check_named_resources launch
  for service in server web scanner; do
    if docker_local image inspect "$(image_tag "$service")" >/dev/null 2>&1; then
      fail '此 run ID 的 image 標籤已存在，請改用新 ID。'
    fi
  done
  local docker_ports
  docker_ports=$(docker_local ps --format '{{.Ports}}')
  if lsof -nP -iTCP:"$port" -sTCP:LISTEN >/dev/null || [[ $docker_ports == *":$port->"* ]]; then
    fail "本機埠 $port 已使用，請另選一個。"
  fi
  compose config --quiet
  mkdir "$evidence"
  printf '# SkillHub 驗證 %s\n\n' "$run_id" > "$report"
  neighbor_services > "$scratch/neighbors"
  report_line "- Git checkout ${revision}，Compose project ${project}，本機埠 $port"
  if [[ -n $(git status --porcelain) ]]; then
    report_line '- 建置時工作樹含未提交變更。'
  fi
  printf '%s\n' "$context" "$daemon" "$port" "$revision" "$lock_id" > "$scratch/owner.new"
  mv -- "$scratch/owner.new" "$scratch/owner"
  trap release_local_operation EXIT
}

read_owner() {
  [[ -f $scratch/owner && ! -L $scratch && -f $report ]] || fail '找不到本次執行的資源記錄。'
  {
    read -r context
    read -r daemon
    read -r port
    read -r revision
    read -r lock_id
  } < "$scratch/owner"
  [[ $port =~ ^[1-9][0-9]{3,4}$ ]] || fail '本次執行的埠記錄無效。'
  verify_local_context
  [[ $(docker_local info --format '{{.ID}}') == "$daemon" ]] || fail 'Docker daemon 已變更，請使用啟動時的本機 Docker。'
  [[ $(docker_local container inspect --format '{{.Id}} {{index .Config.Labels "skillhub.verify.checkout"}}' "$reservation") \
    == "$lock_id $checkout_id" ]] || fail 'Docker run ID 的保留記錄與本次工作樹不符。'
}

doctor() {
  [[ $(git rev-parse HEAD) == "$revision" ]] || fail '目前 checkout 與啟動時的 Git SHA 不同。'
  [[ $(compose port web 80) == "127.0.0.1:$port" ]] || fail '前端埠與本次執行記錄不符。'
  local service container actual built health
  for service in server web; do
    container=$(compose ps -q "$service")
    [[ -n $container ]] || fail "$service 未運作。"
    actual=$(docker_local inspect --format '{{.Image}}' "$container")
    built=$(docker_local image inspect --format '{{.Id}}' "$(image_tag "$service")")
    health=$(docker_local inspect --format '{{.State.Health.Status}}' "$container")
    [[ $actual == "$built" && $health == healthy ]] || fail "$service 的 image 或健康狀態不符。"
  done
  local url="http://127.0.0.1:$port"
  curl --noproxy '*' --max-time 10 -fsS "$url/nginx-health" >/dev/null
  [[ $(curl --noproxy '*' --max-time 10 -sS -o /dev/null -w '%{http_code}' "$url/api/v1/auth/me") == 401 ]] ||
    fail '同源 API 的匿名預檢未回傳 HTTP 401。'
  report_line '- Doctor 通過，前後端 image 與健康檢查符合本次執行，同源匿名會話查詢回傳 HTTP 401。'
}

prepare_browser() {
  export PLAYWRIGHT_BASE_URL="http://127.0.0.1:$port"
  export NO_PROXY=127.0.0.1,localhost,::1 no_proxy=127.0.0.1,localhost,::1
  unset DEBUG PWDEBUG
  cd "$root/web"
}

drive() {
  local feature=${3:-} spec title expected=1
  case "$feature" in
    login)
      spec=auth-entry.spec.ts
      title='logs in to an explicit local destination on the isolated runtime'
      export SKILLHUB_RUNTIME_E2E=1
      ;;
    anonymous)
      spec=route-guard.spec.ts
      title='redirects anonymous users to login for protected routes'
      ;;
    publish)
      spec=publish-flow-ui.spec.ts
      title='publishes a generated skill package from dashboard page'
      ;;
    release-notes)
      spec=release-notes.spec.ts
      title='opens the empty release notes'
      expected=2
      ;;
    *) fail '功能可選 login、anonymous、publish 或 release-notes。' ;;
  esac
  prepare_browser
  cat > "$scratch/playwright.config.cjs" <<'CONFIG'
const base = require('../../../web/playwright.config.ts').default

module.exports = {
  ...base,
  testDir: '../../../web/e2e',
  use: { ...base.use, screenshot: 'off', trace: 'off', video: 'off' },
}
CONFIG
  local result=0 stats
  local raw_report="$scratch/$feature.json"
  report_line "- Drive $feature 執行 pnpm exec playwright test e2e/$spec --grep \"$title\" --project=chromium --workers=1 --retries=0 --trace=off --reporter=json。"
  pnpm exec playwright test --config "$scratch/playwright.config.cjs" "e2e/$spec" --grep "$title" \
    --project=chromium --workers=1 --retries=0 --trace=off --reporter=json --output "$scratch/test-results" \
    > "$raw_report" 2> "$scratch/$feature.stderr" || result=$?
  if ! stats=$(node -e '
    const { stats } = JSON.parse(require("node:fs").readFileSync(process.argv[1], "utf8"))
    const counts = [stats.expected, stats.skipped, stats.unexpected, stats.flaky]
    if (!counts.every(Number.isSafeInteger)) process.exit(2)
    process.stdout.write(counts.join(" "))
  ' "$raw_report" 2>/dev/null); then
    report_line "- Drive $feature 失敗，Playwright 退出碼 ${result}，未取得有效的測試計數。"
    return 1
  fi
  local passed skipped failed flaky
  read -r passed skipped failed flaky <<< "$stats"
  report_line "- Drive $feature 退出碼 ${result}，$passed passed、$skipped skipped、$failed failed、$flaky flaky。"
  if [[ $result != 0 || $passed != "$expected" || $skipped != 0 || $failed != 0 || $flaky != 0 ]]; then
    report_line "- Drive $feature 判定失敗，必須通過 $expected 項且沒有跳過、失敗或不穩定用例。"
    return 1
  fi
  rm -- "$raw_report" "$scratch/$feature.stderr"
}

negative() {
  prepare_browser
  local script="$scratch/negative.mjs"
  cat > "$script" <<'SCRIPT'
import { createRequire } from 'node:module'

const requireFromWeb = createRequire(new URL('../../../web/package.json', import.meta.url))
const { chromium } = requireFromWeb('@playwright/test')
const baseURL = process.env.PLAYWRIGHT_BASE_URL
const protectedPath = '/dashboard'
const loginPath = '/login?returnTo=%2Fdashboard'
const browser = await chromium.launch()
let verdict
try {
  const context = await browser.newContext({ baseURL })
  const page = await context.newPage()
  await page.addInitScript(() => localStorage.setItem('i18nextLng', 'en'))
  await page.goto(protectedPath, { timeout: 10_000 })
  const outcome = await Promise.any([
    page.waitForURL(baseURL + loginPath, { timeout: 10_000 }).then(() => 'login'),
    page.getByRole('heading', { name: 'Dashboard', exact: true })
      .waitFor({ timeout: 10_000 }).then(() => 'dashboard'),
  ])
  const status = (await context.request.get('/api/v1/auth/me', { timeout: 10_000 })).status()

  if (outcome === 'login' && status === 401) verdict = 'denied'
  else if (outcome === 'dashboard') verdict = 'allowed'
} finally {
  await browser.close()
}

if (verdict === 'denied') {
  console.log('判定失敗，缺少登入會話。匿名請求回傳 HTTP 401，瀏覽器轉到 /login?returnTo=%2Fdashboard。')
  process.exitCode = 1
} else if (verdict === 'allowed') {
  console.log('匿名頁面顯示 Dashboard，刻意設定的錯誤預期竟然成立。')
} else {
  process.exitCode = 2
}
SCRIPT
  local result=0 message
  message=$(
    trap - ERR
    node "$script" 2>/dev/null
  ) || result=$?
  rm -- "$script"
  case "$result:$message" in
    '1:判定失敗，缺少登入會話。'*|'0:匿名頁面顯示 Dashboard，'*)
      report_line "- 負例退出碼 ${result}。$message" ;;
    *)
      report_line "- 負例退出碼 2。未取得可判定的瀏覽器結果（瀏覽器程序退出碼 ${result}）。"
      return 2 ;;
  esac
  exit "$result"
}

cleanup() {
  mkdir "$scratch/operation" || fail '此 run ID 有啟動或清理正在執行，或缺少本次暫存記錄。'
  trap release_local_operation EXIT
  read_owner
  check_named_resources cleanup
  compose down --volumes
  local service tag
  for service in server web scanner; do
    tag=$(image_tag "$service")
    if docker_local image inspect "$tag" >/dev/null 2>&1; then docker_local image rm "$tag"; fi
    if docker_local image inspect "$tag" >/dev/null 2>&1; then fail '本次專用 image 標籤尚存在。'; fi
  done
  local remaining before after comparison_error=0
  remaining=$(project_resources)
  [[ -z $remaining ]] || fail '本次 Compose project 尚有殘留資源。'
  before=$(cat "$scratch/neighbors") || comparison_error=1
  after=$(neighbor_services) || comparison_error=1
  docker_local container rm "$lock_id" >/dev/null
  rm -r -- "$scratch"
  trap - EXIT
  test -s "$report"
  printf '證據仍可讀取 %s\n' "$report"
  if [[ $comparison_error != 0 ]]; then
    report_line '- Cleanup 已移除本次資源與暫存。無法完整盤點其他服務。'
    return 2
  elif [[ $before == "$after" ]]; then
    report_line '- Cleanup 完成。已移除專案容器、網路、資料卷、專用 image 標籤、run ID 保留容器與暫存。其他使用 3000、8080、18080 的容器在清理前後相同。'
  else
    report_line '- Cleanup 已移除本次資源與暫存。其他容器在驗證期間有變化。'
    diff -u <(printf '%s\n' "$before") <(printf '%s\n' "$after") || true
    return 2
  fi
}

case "$action" in
  launch)
    begin "$@"
    check_web_env
    report_line '- Launch 執行 Compose build server web skill-scanner，先啟動依賴，再啟動前後端。'
    compose build server web skill-scanner
    compose up -d --wait --wait-timeout 180 postgres redis minio skill-scanner
    compose up -d --wait --wait-timeout 180 server web
    ;;
  doctor) read_owner; doctor ;;
  drive) read_owner; doctor; drive "$@" ;;
  negative) read_owner; doctor; negative ;;
  cleanup) cleanup ;;
esac
