#!/usr/bin/env bash
set -eu
umask 077

skill_path=.claude/skills/verify-skillhub
source_script=${1:-$(dirname "$0")/verify.sh}
if [[ $# -gt 1 || ! -f $source_script ]]; then
  printf '用法為 %s [VERIFY_SH]\n' "$0" >&2
  exit 2
fi
suite=$(mktemp -d "${TMPDIR:-/tmp}/skillhub-selftest.XXXXXX")
trap 'rm -rf -- "$suite"' EXIT
suite=$(cd "$suite" && pwd -P)
mkdir "$suite/bin"
printf 'REAL_RM=%q\n' "$(command -v rm)" > "$suite/tools"

# verify.sh clears the Docker environment. The temporary shim loads the
# per-case environment from this suite, without any hook in verify.sh.
cat > "$suite/bin/shim" <<'SHIM'
#!/usr/bin/env bash
set -eu
stub=$(cd "$(dirname "$0")/.." && pwd -P)
source "$stub/tools"
source "$stub/controls"
tool=${0##*/}
unexpected() {
  printf '%s %s\n' "$tool" "$*" >> "$MOCK/unexpected"
  exit 97
}
present() { [[ -f $MOCK/$1 ]]; }
emit_if_present() {
  if present "$1"; then printf '%s\n' "$2"; fi
}

lock_id=1234567890abcdef1234567890abcdef1234567890abcdef1234567890abcdef
case "$tool" in
  lsof) exit 1 ;;
  curl)
    [[ $* == *'/nginx-health' ]] || unexpected "$@"
    : > "$MOCK/curl-called"
    exit "${CURL_STATUS:-97}" ;;
  rm)
    if [[ ${RM_STATUS:-0} != 0 && ${*: -1} == "$SCRATCH" ]]; then
      "$REAL_RM" -f -- "$SCRATCH/raw.first"
      exit "$RM_STATUS"
    fi
    exec "$REAL_RM" "$@" ;;
  docker)
    if [[ ${1:-} == --context ]]; then
      [[ ${2:-} == selftest ]] || unexpected "$@"
      shift 2
    fi ;;
  *) unexpected "$@" ;;
esac

case "$1:$2" in
  context:show) printf '%s\n' selftest ;;
  context:inspect) printf '%s\n' unix:///skillhub-selftest.sock ;;
  info:--format) printf '%s\n' selftest-daemon ;;
  container:create)
    while [[ $# -gt 1 && $1 != --label ]]; do shift; done
    [[ $1 == --label ]] || unexpected "$@"
    printf '%s\n' "${2#skillhub.verify.checkout=}" > "$MOCK/lock"
    printf '%s\n' "$lock_id" ;;
  container:inspect)
    present lock || exit 1
    printf '%s %s\n' "$lock_id" "$(cat "$MOCK/lock")" ;;
  container:rm)
    [[ $3 == "$lock_id" ]] && present lock || unexpected "$@"
    "$REAL_RM" -- "$MOCK/lock" ;;
  compose:--env-file)
    shift
    while [[ $1 == -* ]]; do
      case "$1" in
        --env-file|--project-directory|-p|-f) shift 2 ;;
        *) unexpected "$@" ;;
      esac
    done
    case "$1" in
      config) ;;
      build)
        for service in server web scanner; do : > "$MOCK/image-$service"; done ;;
      up) : > "$MOCK/compose" ;;
      down)
        [[ $2 == --volumes ]] || unexpected "$@"
        if [[ ${DOCKER_DOWN_STATUS:-0} != 0 ]]; then
          printf '%s\n' "${DOCKER_DOWN_OUTPUT:-}"
          exit "$DOCKER_DOWN_STATUS"
        fi
        "$REAL_RM" -f -- "$MOCK/compose" ;;
      port) printf '%s\n' "127.0.0.1:$VERIFY_PORT" ;;
      ps) printf '%s\n' "selftest-$3" ;;
      *) unexpected "$@" ;;
    esac ;;
  ps:-aq)
    case "$*" in
      "ps -aq --filter label=com.docker.compose.project=$PROJECT")
        if [[ -n ${DOCKER_PS_OUTPUT+x} ]]; then
          printf '%s' "$DOCKER_PS_OUTPUT"
        else
          emit_if_present compose selftest-container
        fi
        exit "${DOCKER_PS_STATUS:-0}" ;;
      "ps -aq --no-trunc --filter id=$lock_id") emit_if_present lock "$lock_id" ;;
      *) unexpected "$@" ;;
    esac ;;
  ps:--format) ;;
  network:ls|volume:ls)
    case "$3" in
      --filter)
        name=${4#name=^}
        name=${name%\$}
        emit_if_present compose "$name $PROJECT" ;;
      -q) emit_if_present compose "selftest-$1" ;;
      *) unexpected "$@" ;;
    esac ;;
  network:inspect|volume:inspect)
    present compose || exit 1
    printf '%s\n' "$PROJECT" ;;
  image:ls)
    shift 2
    references=()
    while [[ $# -gt 0 ]]; do
      case "$1" in
        --format) shift 2 ;;
        --filter)
          [[ ${2:-} == reference=* ]] || unexpected "$@"
          references+=("${2#reference=}")
          shift 2 ;;
        *) unexpected "$@" ;;
      esac
    done
    [[ ${#references[@]} -gt 0 ]] || references=('*')
    for service in server web scanner; do
      tag="skillhub-verify-$service:$PROJECT"
      for reference in "${references[@]}"; do
        if [[ $tag == $reference ]]; then
          emit_if_present "image-$service" "$tag"
          break
        fi
      done
    done ;;
  image:inspect|image:rm)
    tag=${*: -1}
    service=${tag%%:*}
    service=${service#skillhub-verify-}
    [[ $tag == "skillhub-verify-$service:$PROJECT" && $service =~ ^(server|web|scanner)$ ]] || unexpected "$@"
    present "image-$service" || exit 1
    if [[ $2 == inspect ]]; then
      printf '%s\n' "selftest-image-$service"
    else
      if [[ ${DOCKER_UNTAG_STATUS:-0} != 0 ]]; then
        printf '%s\n' "${DOCKER_UNTAG_OUTPUT:-}"
        exit "$DOCKER_UNTAG_STATUS"
      fi
      "$REAL_RM" -- "$MOCK/image-$service"
      printf '%s\n' "$tag" > "$MOCK/untagged-$service"
    fi ;;
  inspect:--format)
    case "$3" in
      '{{.Image}}') printf 'selftest-image-%s\n' "${4#selftest-}" ;;
      '{{.State.Health.Status}}') printf '%s\n' healthy ;;
      *) unexpected "$@" ;;
    esac ;;
  *) unexpected "$@" ;;
esac
SHIM
chmod +x "$suite/bin/shim"
for tool in docker rm curl lsof node; do ln -s shim "$suite/bin/$tool"; done

controls() {
  {
    printf 'MOCK=%q\nPROJECT=%q\nSCRATCH=%q\n' "$mock" "$project" "$scratch"
    for setting in "$@"; do printf 'export %s=%q\n' "${setting%%=*}" "${setting#*=}"; done
  } > "$suite/controls"
}

invoke() {
  local target=$1
  shift
  status=0
  (
    unset DOCKER_HOST
    export PATH="$suite/bin:$PATH"
    bash "$target/$skill_path/verify.sh" "$@" "$run_id"
  ) > "$log" 2>&1 || status=$?
  if [[ -s $mock/unexpected ]]; then
    cat "$mock/unexpected" >&2
    exit 1
  fi
}

assert() {
  local message=$1
  shift
  if ! "$@"; then
    printf '  %s\n' "$message" >&2
    failures=$((failures + 1))
  fi
}

setup() {
  run_id=$1
  project=skillhub-verify-$run_id
  local fixture="$suite/$run_id"
  checkout="$fixture/owner"
  mock="$fixture/mock"
  log="$fixture/command.log"
  scratch="$checkout/.dev/verification-state/$project"
  report="$checkout/.dev/verification/$run_id/report.md"
  mkdir -p "$checkout/$skill_path" "$mock" || exit 1
  cp -- "$source_script" "$checkout/$skill_path/verify.sh" || exit 1
  git init -q "$checkout" || exit 1
  git -C "$checkout" -c user.name=Selftest -c user.email=selftest@example.test \
    -c commit.gpgSign=false -c core.hooksPath=/dev/null commit --allow-empty -qm fixture || exit 1
  controls || exit 1
  invoke "$checkout" launch
  if [[ $status != 0 ]]; then
    printf '  Launch 建立案例失敗，退出碼 %s\n' "$status" >&2
    cat "$log" >&2
    exit 1
  fi
  receipt="$checkout/.dev/verification-runs/$project/owner"
  if [[ ! -s $receipt ]]; then receipt="$scratch/owner"; fi
  test -s "$receipt" || exit 1
  printf '%s\n' fixture > "$scratch/raw.first"
  printf '%s\n' fixture > "$scratch/raw.second"
}

assert_clean() {
  assert "Cleanup 預期退出 0，實際為 $status" test "$status" -eq 0
  assert '暫存私有目錄仍在' test ! -e "$scratch"
  assert 'Docker 保留容器仍在' test ! -e "$mock/lock"
  assert 'Compose 資源仍在' test ! -e "$mock/compose"
  for service in server web scanner; do
    assert "image $service 標籤仍在" test ! -e "$mock/image-$service"
    assert "image $service 缺少 untag 紀錄" test -s "$mock/untagged-$service"
  done
  if [[ $receipt == "$scratch/owner" ]]; then
    assert '與暫存同目錄的舊版收據仍在' test ! -e "$receipt"
  else
    assert '獨立保存的清理收據遺失' test -s "$receipt"
  fi
  assert '驗證報告遺失' test -s "$report"
}

cleanup_failure() {
  controls "$@"
  invoke "$checkout" cleanup
  assert "故障的 Cleanup 預期非零，實際為 $status" test "$status" -ne 0
  assert '故障時回報清理成功' test "$(grep -cF 'Cleanup 完成' "$log")" -eq 0
  assert '故障後所有權收據遺失' test -s "$receipt"
  assert '故障後 Docker 保留容器遺失' test -s "$mock/lock"
  assert '故障後待清除的暫存遺失' test -f "$scratch/raw.second"
}

case_ps() {
  cleanup_failure DOCKER_PS_STATUS=79 DOCKER_PS_OUTPUT=
  assert '模擬盤點失敗前 Compose 資源應已移除' test ! -e "$mock/compose"
  controls
  invoke "$checkout" cleanup
  assert_clean
}

case_scratch() {
  cleanup_failure RM_STATUS=79
  assert '暫存只刪除了一部分的演練未觸發' test ! -e "$scratch/raw.first"
  controls
  invoke "$checkout" cleanup
  assert_clean
}

case_down() {
  cleanup_failure DOCKER_DOWN_STATUS=79 DOCKER_DOWN_OUTPUT='selftest down failure'
  assert '沒有到達模擬的 down 故障點' grep -Fq 'selftest down failure' "$log"
  assert 'down 失敗後應保留 Compose 資源' test -e "$mock/compose"
  controls
  invoke "$checkout" cleanup
  assert_clean
}

case_untag() {
  cleanup_failure DOCKER_UNTAG_STATUS=79 DOCKER_UNTAG_OUTPUT='selftest untag failure'
  assert '沒有到達模擬的 untag 故障點' grep -Fq 'selftest untag failure' "$log"
  assert 'untag 失敗後應保留待移除的 image 標籤' test -e "$mock/image-server"
  controls
  invoke "$checkout" cleanup
  assert_clean
}

case_foreign() {
  local foreign="${checkout%/*}/foreign"
  local foreign_receipt="$foreign${receipt#"$checkout"}"
  mkdir -p "$foreign/$skill_path" "$(dirname "$foreign_receipt")" "$foreign/.dev/verification/$run_id"
  cp -- "$checkout/$skill_path/verify.sh" "$foreign/$skill_path/verify.sh"
  cp -- "$receipt" "$foreign_receipt"
  printf '%s\n' '# Foreign fixture' > "$foreign/.dev/verification/$run_id/report.md"
  cp -R -- "$mock" "${checkout%/*}/docker-before"
  invoke "$foreign" cleanup
  assert "其他工作樹預期退出 2，實際為 $status" test "$status" -eq 2
  assert '拒絕原因應是工作樹不符' grep -Fq '工作樹不符' "$log"
  assert '其他工作樹變更了 Docker 資源' diff -qr "${checkout%/*}/docker-before" "$mock"
  assert '原工作樹的所有權收據遺失' test -s "$receipt"
  assert '原工作樹的暫存被移除' test -f "$scratch/raw.second"
}

case_normal() {
  invoke "$checkout" cleanup
  assert_clean
}

case_doctor() {
  controls CURL_STATUS=79
  invoke "$checkout" negative
  assert "Doctor 故障預期退出 2，實際為 $status" test "$status" -eq 2
  assert 'Doctor 未到達預期的 HTTP 故障點' test -e "$mock/curl-called"
  assert 'Doctor 故障後所有權收據遺失' test -s "$receipt"
  assert 'Doctor 故障後原有暫存遺失' test -f "$scratch/raw.second"
  assert 'Doctor 故障後啟動了負例瀏覽器程序' test ! -e "$scratch/negative.mjs"
}

passed=0
failed=0
for name in ps scratch down untag foreign normal doctor; do
  if (
    failures=0
    setup "$name"
    "case_$name"
    test "$failures" -eq 0
  ); then
    printf 'PASS %s\n' "$name"
    passed=$((passed + 1))
  else
    printf 'FAIL %s\n' "$name"
    failed=$((failed + 1))
  fi
done
printf '%s passed, %s failed\n' "$passed" "$failed"
test "$failed" -eq 0
