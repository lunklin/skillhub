## Implementation

- [x] Add safe authenticated package preview and version-bound optional display name.
- [x] Preserve snapshot compatibility and lifecycle metadata across approval/yank/promotion.
- [x] Implement web prefill with user-edit and stale-response protection.
- [x] Show one management status with pending metadata and full copyable detail coordinate.
- [x] Update generated API types and user guides.

## Verification

- [ ] Complete one independent exact-diff Review and freeze code/base.
- [x] Review focused test design and run source checks.
- [ ] Refresh the existing preview and verify web publish, owner/public isolation, approval, rollback, promotion and package byte preservation.
- [ ] Update PR #957 and the canonical validation report; retain preview for user acceptance.

2026-12-03 在 fork 重跑 Web 展示名稱回歸、待審隔離、撤下回退與固定版本下載。上游 PR #957 已合併，fork 的補驗結果見[驗收紀錄](../archive/2026-12-03-unify-review-workbench/acceptance.md)。
