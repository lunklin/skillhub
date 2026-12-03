## 1. Persistence and domain model

- [x] 1.1 Add Flyway migrations for `skill_suite`, `skill_suite_version`, and `skill_suite_version_member`, including per-type slug uniqueness, version uniqueness, version-level visibility, ordering, snapshot fields, indexes, and `ON DELETE SET NULL` member references.
- [x] 1.2 Implement Suite aggregate entities, statuses, repositories, package boundaries, and domain invariants for 100-member limits, exact versions, duplicate detection, and Entry Skill membership.
- [x] 1.3 Add focused repository and domain tests for same-slug Skill/Suite coexistence, immutable published versions, hard-deleted member snapshots, and latest-version recalculation.
- [x] 1.4 Implement computed Suite availability and blocking reasons without adding degraded to the persisted SuiteVersion lifecycle enum.

## 2. Lifecycle, authorization, and review

- [x] 2.1 Implement Suite draft, submit, approve, reject, direct-private-publish, yank, hide, restore, archive, and delete workflows without Member lifecycle side effects.
- [x] 2.2 Generalize review tasks to typed subjects, backfill existing rows as `SKILL_VERSION`, and preserve all existing Skill review behavior and queries.
- [x] 2.3 Reuse Namespace/platform authorization rules and add Suite-specific audit events for every material lifecycle action.
- [x] 2.4 Add tests covering roles, self-review rules, member eligibility revalidation at submit/approve/publish, visibility compatibility, namespace freeze/archive, and non-cascading governance.
- [x] 2.5 Add a rollout compatibility gate so Suite review writes are enabled only after all active application versions support typed review subjects.
- [x] 2.6 Implement rejected-to-draft resubmission with immutable review rounds, and prevent published/yanked version edits.

## 3. Server API and search

- [x] 3.1 Add transport-only Suite controllers and application services for management, version history, review actions, detail, and typed resolution of install plans.
- [x] 3.2 Add a typed resource discovery projection with `resourceType` and Suite metadata while keeping the existing Skill search endpoint Skill-only.
- [x] 3.3 Return ordered Member snapshots, mandatory Entry Skill, availability, and degraded reasons without N+1 member resolution.
- [x] 3.4 Regenerate `web/src/api/generated/schema.d.ts` with `make generate-api` and run the OpenAPI drift check.
- [x] 3.5 Record idempotent Suite-plan statistics with a client retry key and server operation ID; keep Member counters on actual existing download requests.
- [x] 3.6 Add a server-filtered Member candidate query scoped by caller access, Suite Namespace, target visibility, current installability, and exact versions.

## 4. Web experience

- [x] 4.1 Add typed Skill/Suite search cards and independent Suite list/detail/version routes.
- [x] 4.2 Add Suite creation and draft editing with the server-filtered Member picker, exact published versions, ordering, visibility, and mandatory Entry Skill.
- [x] 4.3 Extend the review center with typed Suite review details and ensure existing Skill review actions remain unchanged.
- [x] 4.4 Add install instructions using `skillhub suite install`, degraded-member explanations, and responsive/error/loading/empty states.
- [x] 4.5 Default Member selection to the current installable version, display the pinned exact version, and provide an explicit version-diff update action for drafts.
- [x] 4.6 Complete Web management for new versions, rejected-version reopen, yank, hide/restore, archive/unarchive, and guarded deletion using Server-derived capabilities.
- [x] 4.7 Add a versioned Markdown overview and browsable Member Skill cards with display metadata, pinned versions, Entry markers, and tombstone handling.
- [x] 4.8 Show privacy-filtered current Suite references on an Entry Skill detail page while preserving standalone Skill installation.

## 5. CLI and local lifecycle

- [x] 5.1 Add `skillhub suite install/check/upgrade/remove` and a typed Suite resolver without changing `skillhub install` resolution.
- [x] 5.2 Extend the existing staged installer to preflight, download, fingerprint-check, lock, commit, and roll back all Members and selected Agent targets as one operation.
- [x] 5.3 Extend inventory with backward-compatible Suite snapshots and multi-source `installedBy` provenance.
- [x] 5.4 Implement safe Suite removal that preserves direct-installed, shared, unknown-source, or locally modified Member directories.
- [x] 5.5 Add CLI tests for same-slug Skill/Suite, missing permissions, unavailable members, checksum failure, disk/rename failure, incomplete rollback reporting, shared members, legacy inventory, and multi-Agent targets.
- [x] 5.6 Add Server capability detection and old-Server/new-CLI plus new-Server/old-CLI compatibility tests.

## 6. Documentation and validation

- [x] 6.1 Document the reserved `suite.yaml` interchange format, Suite/Skill terminology, typed coordinates, lifecycle boundaries, CLI commands, compatibility, and operator limits.
- [x] 6.2 Run targeted backend tests, `make test-backend-app`, frontend unit/type/lint checks, CLI tests/build, and OpenAPI drift validation.
- [x] 6.3 Build exact-SHA local Server/Web images and run authenticated Compose smoke tests for ordinary Skill and Suite flows.
- [x] 6.4 Execute the Server/Web OpenSpec scenario matrix, including normal flow, same-slug compatibility, lifecycle independence, degraded members, authorization, review-history retention, transactional rollback, rolling review migration, and non-cascading deletion.
- [x] 6.5 Execute the deferred CLI scenario matrix, including atomic failure/recovery, upgrade, removal, legacy inventory, and old/new Server/CLI combinations.
- [x] 6.6 Complete independent review of the final delivery, manual Web retest instructions, privacy/readiness checks, and the Chinese merge-readiness report before requesting merge authorization.

## 2026-12-03 相容性補驗

以 `2629d021` 和導入 Suite 前的 `25e18e04` 分別建置 Server 與 CLI。兩個 Server 各使用隔離的 PostgreSQL 16、Redis 和檔案儲存。

- 新 CLI 向舊 Server 安裝 Suite，收到退出碼 6 與明確的不支援訊息。目標目錄及 inventory 沒有技能寫入。同一新 CLI 可從該 Server 安裝普通 Skill 的固定版。
- 舊 CLI 可在新 Server 安裝普通 Skill 的固定版。兩個方向均逐位元組比對落地的 `SKILL.md`。
- 新 CLI 用具有 `skill:read` 的專用測試 PAT 從新 Server 安裝並檢查 Suite。原本沒有 Suite 欄位的 inventory 成功加入 Suite 來源。移除 Suite 後，原有直接安裝及其檔案仍保留。
- CLI 定向回歸覆蓋 fingerprint 不符、部分提交回滾、跨 Agent 回滾、備份保留、升級與安全移除。這些用例驗證操作失敗後的恢復。程序強制終止後的恢復未實跑。
- 真實 HTTP smoke 通過精確成員計畫、冪等收據，以及成員被隱藏、歸檔、撤下、刪除後的新安裝拒絕。工作區操作見 [Bundle 驗收紀錄](../archive/2026-12-03-add-suite-bundle-publishing/workspace-validation.md)。

## 核心獨立覆核

2026-12-03 第 1 輪覆核候選 `516de30c4de5afd0b8d41d7c73373877f047e667`。非實作者以隔離工作樹覆核，起迄均為同一提交且工作樹乾淨。判定未通過，6.6 維持待驗。

| 項目 | 嚴重度 | 下輪驗收條件 |
|---|---|---|
| SUITE-01 固定成員下載 | P1 | 計畫和下載使用同一版本 ID，取檔時重新驗證權限。合成同名技能並存時，已批准的固定成員檔案符合計畫指紋。 |
| SUITE-02 共享安裝 | P1 | 相同版本字串且指紋有衝突時，保留原目錄與各 Suite 的安裝來源紀錄。 |
| SUITE-03 安裝狀態 | P2 | `suite check` 比對精確成員集合與指紋並顯示差異。 |
| SUITE-04 詳情可安裝性 | P2 | 詳情與計畫對同一讀者判定一致，受限成員維持脫敏。 |

覆核通過 OpenSpec strict 及差異格式檢查，以原始碼、既有隔離日誌和 CLI 記憶體測試確認上述缺口。程序強制終止恢復與混版共庫遷移仍待實跑。Bundle 工作區的交付與證據已列入歸檔紀錄。

## 四項覆核修正

| 項目 | 改動與驗證 |
|---|---|
| SUITE-01 | Suite 安裝地址在既有下載接口攜帶固定版本 ID。服務重新檢查座標、讀取權限及發布可用性。隔離 PostgreSQL 及物件儲存測試保留同名草稿，使用實際 CLI 安裝並比對已批准成員的套件指紋與落地內容。計畫重送保留 operation ID。 |
| SUITE-02 | 相同版本字串搭配不同 fingerprint 視為不同安裝內容。CLI 測試確認共享目標在一般及強制選項下都拒絕覆寫，原檔與來源紀錄保持一致。 |
| SUITE-03 | CLI 比對固定版和最新遠端快照的精確成員版本與 fingerprint。CLI 分別列出已安裝版與最新版的差異。回歸也涵蓋最新版恰好符合本機、已安裝版卻有成員及指紋變更的情形。 |
| SUITE-04 | 詳情和計畫均依當前讀者評估成員。隔離帳號驗證受限讀者收到不可用狀態且即時展示資料維持脫敏，具權限的管理員可下載。Chromium 驗證兩種讀者的安裝按鈕及固定版連結。 |

既有下載計數沿用原服務，OpenAPI 由運行中的候選重新產生。6.6 的整體獨立覆核與正式交付仍以最終候選的證據為準。

第 2 輪獨立覆核確認 SUITE-01、SUITE-02、SUITE-04 通過，並提出 SUITE-03 的差異呈現缺口。補正後 33 項 CLI 定向測試通過，實際 CLI 對隔離服務的安裝與差異回報通過。

## 2026-12-03 最終獨立覆核

第 6 輪覆核 `pass`。獨立覆核者 Codex（gpt-6.2-sol）在隔離工作樹覆核候選 `8bd477b1c29813be16a446826cde78701ff7b539`，起迄提交一致且工作樹乾淨。基準為 `d985001e8baa87b769009358f6f5604690a0674d`。

SUITE-01 至 SUITE-07 全數通過。固定版本下載、共享安裝、CLI 快照差異、讀者可安裝性、固定版瀏覽、歸檔脫敏及字串版本返回均已核對。覆核者定向重跑 72 項 Web 測試。隔離 Chromium 確認 Suite 版本 `1` 與 `2.0.0` 並存時，從公開詳情、成員及歷史版本返回均保留原先版本，管理頁也保留原頁籤。

人工 Web 複驗、隱私與回退限制詳見 [驗收紀錄](./acceptance.md)。本次部署不需新增遷移，可回退應用與 CLI。兩個應用版本並行共用資料庫、CLI 強制終止後的恢復仍未實跑。

## 2026-12-03 結案

Skill Suite 的 OpenSpec 任務與最終獨立覆核已完成。PR #34 合併後，已部署 `d494912cf63d901ab96be98627be7f30fc36ed3e` 至 Mac mini 並驗證正式服務健康。合併、備份、回退點及驗收範圍均已記錄。[驗收紀錄](./acceptance.md) · [部署紀錄](./deployment.md)
