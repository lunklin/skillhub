## Implementation

- [x] 新增平台级 Organization 创建 API，验证初始 owner，原子写入组织、成员、角色和审计。
- [x] 保持平台角色与租户成员权限分离，不开放企业登录与组织同步。
- [x] 从当前分支应用运行结果生成并提交 OpenAPI 类型。

## Verification

- [x] 集成测试覆盖成功、仅 owner 可进入组织详情、非管理员、禁用/不存在 owner、重复 slug，以及审计失败时四类写入的事务回滚。
- [x] 完整后端测试、Web typecheck/lint 和 OpenSpec strict validation 通过。
- [x] 核对原 PR 最终 diff、敏感信息与精确 SHA，复核已合并版本并完成隔离运行验收。上游合併前證據見 [verification.md](./verification.md)。

## 2026-12-04 合併後驗收

- [#902](https://github.com/iflytek/skillhub/pull/902) 已合入 `455cbb5ba5e3356030b4b66e24e4de8334cd926e`。核對其最終差異與目前 `d8acbf08bafef354cb8579c16e07e5ecdeb6a3c5` 的實作。合併後驗收使用 Server 來源 `6682b0e7` 的相同 Git tree。
- 隔離 HTTP 實測一般使用者建立遭拒，`SUPER_ADMIN` 建立成功，只有指定初始 owner 可讀組織。PostgreSQL 讀回一筆 `ACTIVE` 成員、一筆 `ORG_OWNER` 與正確操作人的建立審計。重複 slug、停用及不存在的 owner 遭拒。
- 在隔離 PostgreSQL 暫時令審計寫入失敗。HTTP 回 500，組織、成員、角色與審計計數全部保持原值。移除測試條件後以原 slug 重試，四筆資料同時寫入。Java 定向驗證中 11 個 Organization 控制器案例通過，涵蓋 OpenAPI 和不合資格帳號。
