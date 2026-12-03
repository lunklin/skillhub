# Skill Suite 正式部署紀錄

2026-12-03 12:53:17（UTC+8），Mac mini 的 SkillHub Server 與 Web 已完成更新並通過正式服務驗收。正式入口為私有 Tailnet HTTPS `18443`，轉發至主機 `127.0.0.1:18080`。[需求 #715](https://github.com/iflytek/skillhub/issues/715) · [PR #34](https://github.com/lunklin/skillhub/pull/34)

## 交付版本與驗證

- 獨立覆核候選為 `8bd477b1c29813be16a446826cde78701ff7b539`。PR head `7686d0b1732973d63211a8d3dea160e5598d956b` 只補上覆核及驗收文件，與候選的 Server、Web、CLI 檔案逐檔一致。
- 合併提交為 `d494912cf63d901ab96be98627be7f30fc36ed3e`，其 Git tree 與 PR head 一致。GitHub 合併時未回報 CI，經使用者授權採用本機驗證。[合併提交](https://github.com/lunklin/skillhub/commit/d494912cf63d901ab96be98627be7f30fc36ed3e)
- 本機驗證包含 Java 410 項、Web 全量重跑 2,047 項、CLI 33 項、隔離 Registry 4 案、Chromium 3 案與 OpenSpec strict。隔離環境已關閉。[驗收紀錄](./acceptance.md)
- 使用既有 Mac mini Docker Compose 流程部署。兩個 `linux/arm64` 發布映像的檔案層與隔離驗收映像逐層一致，正式映像以合併提交標記。

| 項目 | 正式環境讀回 |
| --- | --- |
| Server 映像 ID | `sha256:e9328af63f4dc3e3caa0aba82a9f771665e65ffad586e428533538e1acdf6177` |
| Web 映像 ID | `sha256:e0cbd1107a52a7834d069249330882271fc0d0ac8a7ba50f7f11706fefa3c799` |
| 執行檔與靜態資產 | 運行中的 JAR 與隔離版雜湊相同，Tailnet 實際提供的入口 JavaScript 與新版容器內容相同。 |
| 服務健康 | Server 回 `UP`，Server、Web、PostgreSQL、Redis、掃描器容器均為 `healthy`。Tailnet 首頁、Suite 頁面、登入能力、Registry 搜尋均回 `200`。 |
| 產品讀取 | Suite 搜尋回 `200`，公開 Suite 數量為零。已驗證公開 Skill 固定版本的詳情、檔案清單與 `SKILL.md`。 |
| 資料庫與發布管制 | Flyway 使用 `classpath:db/managed-v132`，V135 的 136 筆遷移紀錄逐筆相同。既有發布設定、受管審核標記與 Tailnet 路由均保留。 |
| 備份與回退 | 切換前 PostgreSQL 與套件卷備份通過可讀性及 SHA-256 驗證。回退點為 `07d5f6ca4edea524bf1c5a9f0ec7541b0e5f0cfc` 的 Server/Web 映像及原 Compose 設定。應用回退維持資料庫 V135。 |

原始收據、映像讀回與備份保存在主機的私有營運紀錄。[受管發布與回退手冊](../../../../docs/managed-skill-submission.md)
