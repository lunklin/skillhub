## 1. Repository read model

- [x] 1.1 Implement paginated repository and member queries over verified source bindings and eligible published versions.
- [x] 1.2 Document and generate the API consumer contract. Verify visibility, renamed repositories, legacy data and stable pagination against PostgreSQL.

## 2. Catalog interaction

- [x] 2.1 Add repository browsing and linkable detail with existing navigation, loading, empty and error patterns.
- [x] 2.2 Verify URL navigation, return paths and responsive behavior in the browser using published and excluded fixtures.

## 3. Snapshot delivery

- [x] 3.1 Capture complete path sets and verify publication, unchanged versions, visibility and historical migration.
- [x] 3.2 Implement snapshot history, exact-version comparison and batch ZIP. Verify desktop, mobile and actual downloaded payloads.
- [x] 3.3 Define and implement the independent CLI install and upgrade contract, including local ownership, conflict handling and recovery.

## 2026-12-04 合併後驗收

- 目錄與快照由 [#1102](https://github.com/iflytek/skillhub/pull/1102) 合入。3.3 的契約由獨立的[批量安裝](../2026-12-04-install-github-repository-skills/tasks.md)與[檢查及升級](../2026-12-04-upgrade-github-repository-skills/tasks.md)交付。兩份驗收紀錄各自記載使用者核准的瀏覽器替代驗收。
- 本輪實際讀回兩個核准快照。比對顯示兩個成員升版及一個新增，舊快照 ZIP 仍含原固定版本。逐一核對 manifest、成員 ZIP SHA-256 和 `SKILL.md`。待審快照的 ZIP 請求遭拒，當前可安裝計畫仍回傳已發布成員。倉庫更名後同 ID 仍可開啟。
- Chrome 桌面與 390 px 通過清單、詳情、歷史、返回查詢、鍵盤與剪貼簿驗收。桌面實際下載的 ZIP 內含三個固定版套件，manifest 雜湊逐個通過。
