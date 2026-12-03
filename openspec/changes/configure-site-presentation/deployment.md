# 第 5–7 項正式部署紀錄

2026-12-04 06:53:48（UTC+8），Mac mini 的 `skillhub-local` 正式服務完成 Web 切換並通過健康讀回。私有 Tailnet HTTPS `18443` 轉發至主機 `127.0.0.1:18080`。站點呈現、首頁推薦及「我的技能」共用此部署紀錄。 [PR #42](https://github.com/lunklin/skillhub/pull/42) · [驗收與結案](./acceptance.md)

## 交付版本

- 來源為合併提交 `a3ec0e41911d4312426016fefae305c9a8af285e`。部署前核對 846 個 Web 追蹤檔與已驗收建置來源相同。正式 `linux/arm64` Web 映像以合併提交標記，檔案層逐層等同隔離 Preview 驗收映像。
- 這次 Compose 更新僅切換 Web 映像。Server、CLI 與部署設定的來源內容和上一版相同。Server、PostgreSQL、Redis、掃描器的容器 ID 與啟動時間在切換前後一致。

| 項目 | 正式環境讀回 |
| --- | --- |
| Web | `skillhub-local/web:managed-a3ec0e41911d`，映像 ID `sha256:213dbefba112677ad21eb1c52654330e867f9657f3d82ce71f624b91d2589912` |
| Server | `skillhub-local/server:managed-6682b0e712d7`，映像 ID `sha256:c7e13456fa5cdc9a7d15025bf73d8d53664322259eece436ff81185bec4c46c4` |
| 實際提供的 Web 入口 | SHA-256 `497969409135bacd8f9e60890451ee6eafd1582d5960fa202af446f99d84b8d6`，與正式容器及套用根路徑替換後的已驗收 Preview 檔案一致。 |
| 正式健康與讀取 | Nginx 健康端點回 `ok`，後端回 `UP`，五個常駐容器均健康。Tailnet 首頁、精選頁、「我的技能」頁面入口、登入能力、公開站點設定、公開推薦、Skill 及 Suite 搜尋回 HTTP 200。匿名身分和站點設定管理 API 回預期的 HTTP 401。正式抽驗範圍為唯讀頁面與 API 讀取。 |
| 資料庫及發布管制 | Flyway 仍採 `classpath:db/managed-v132`，V135 共 136 筆成功遷移紀錄，切換前後逐筆相同。受管發布設定及 Tailnet 路由讀回一致。 |

## 回退與 Preview

首次切換後，健康端點正常。入口雜湊檢查以建置時檔案比對已經 Nginx 啟動程序替換根路徑的檔案，觸發自動回退。回退後原服務健康。將比對基準改為已驗收 Preview 的實際執行檔，再次切換後，正式容器與 Tailnet 提供的檔案均通過雜湊比對。

回退點為 `skillhub-local/web:managed-6682b0e712d7`，映像 ID `sha256:f8bc9559ceacf3e6c20f06e88a06040fd979bcc2b6f600fe9f5ed9f6c82f08e2`。使用收據內的原 Compose 清單只重建 Web，沿用現有 Server 與 V135 資料庫。這條回退路徑已於首次切換實跑。 [既有部署](../archive/2026-12-03-add-skill-presentation-fields/deployment.md)

人工驗收後已關閉隔離 Preview。五個驗收服務均已停止，原 loopback 入口已無回應，隔離資料與驗收證據已保留。正式部署讀回及第一次回退收據保存在主機私有營運目錄 `prod-main-a3ec0e41.hcv6GyKl`。
