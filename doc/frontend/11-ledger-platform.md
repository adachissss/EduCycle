# 校循环 AI 前端 · 11 台账与平台配置模块

阶段 E/F。覆盖范围（全部管理端）：线下款项台账、服务收支台账（含成本录入）、CSV 导出（三类）；平台配置：面交点管理、公告管理、审计日志查询。

边界：台账只读查询 + 成本录入（仅 EXPENSE），不对接支付、无余额概念；线下款项与平台服务收支严格分开，押金与商品交易额不进入任何收入合计；平台配置修改即时影响后续行为（面交点停用不影响已有订单）。

## 1. 路由

| 路由 | 菜单分组 | 角色 |
|---|---|---|
| `/admin/ledger/funds` | 财务 | ADMIN |
| `/admin/ledger/service` | 财务 | ADMIN |
| `/admin/platform/meeting-places` | 平台 | ADMIN |
| `/admin/platform/notices` | 平台 | ADMIN |
| `/admin/audit-logs` | 平台 | ADMIN |

## 2. 接口使用

| 接口 | 使用位置 |
|---|---|
| `GET /api/v1/admin/ledger/funds?from&to&fundType&orderNo&settlement&confirmed&page&size` | 款项台账 |
| `GET /api/v1/admin/ledger/service?from&to&direction&page&size` | 服务台账 |
| `POST /api/v1/admin/ledger/service` | 录入成本 |
| `GET /api/v1/admin/ledger/export?type=FUNDS\|SERVICE&from&to&...` | 台账 CSV 导出 |
| `GET /api/v1/admin/meeting-places` / `POST` / `PUT /{id}` / `PUT /{id}/active` | 面交点 |
| `GET /api/v1/admin/notices` / `POST /admin/notices` | 公告 |
| `GET /api/v1/admin/audit-logs?actorId&action&from&to&page&size` | 审计日志 |
| `POST /api/v1/files`（purpose=evidence） | 成本凭证上传 |
| `GET /api/v1/admin/users?keyword` | 用户搜索（录入成本的提供方/收款方选择） |

## 3. 页面设计

### 3.1 款项台账 `/admin/ledger/funds`

- 筛选栏：`from`/`to` 日期区间（**必填**，默认近 7 天）、`fundType`（全部/货款/租金/押金/退押金/服务费/调整）、`orderNo`（输入）、`settlement`（全部/现金/扫码直付/其他线下/押金抵扣）、`confirmed`（checkbox，仅双方已确认）。
- 表格列：订单号（文本展示；可复制到订单监控按商品/时间定位）、款项类型、金额（元）、付款人、收款人、结算方式、收取时点、声明时间、确认时间、备注。
- 页面提示条：“线下款项为交易双方当面结清的核对记录；押金与货款、租金分开列示，不计入平台收入。”
- 金额逐行展示，不做合计行（避免押金混入收入合计的误读）。
- 导出按钮：`GET /ledger/export?type=FUNDS`（携带当前筛选）→ blob 下载（文件名取 `Content-Disposition`）；失败 toast + traceId。

### 3.2 服务收支台账 `/admin/ledger/service`

- 筛选栏：`from`/`to`（必填，默认近 7 天）、`direction`（全部/收入 INCOME/支出 EXPENSE）。
- 表格列：日期、服务项目 `itemName`、方向标签（收入/支出）、金额（元）、关联订单号（可跳转）、提供者、收款人、确认人、凭证（预览按钮，有 `evidenceFileId` 时）、备注。
- 收入行说明：由服务费款项双方确认结清自动生成（收款方为平台运营账号），不可编辑、不可删除。
- **录入成本**按钮 → Modal（仅 EXPENSE）：

| 字段 | 规则 |
|---|---|
| `itemName` | 必填，1–64（如“清洁耗材”“物料打印”） |
| `amountCents` | 必填，>0，元录入 |
| `orderId` | 可选（输入订单号） |
| `providerId` | 用户搜索选择（提供方） |
| `payeeId` | 用户搜索选择（收款方） |
| `evidenceFileId` | `FileUpload` purpose=`evidence`，可选但推荐 |
| `note` | 说明（凭证与说明至少其一，UI 校验） |

- 提交 `POST /ledger/service` → 成功刷新列表 + toast“已记审计”。
- 导出按钮：`type=SERVICE`（携带筛选）。
- 页面提示条：“平台收入仅来自服务费确认入账；成本手工录入后才可计算服务收支净额（运营统计页展示）。”

### 3.3 面交点 `/admin/platform/meeting-places`

- 表格列：名称、区域 `area`、备注、状态（启用/停用标签）、创建时间、操作。
- 新增/编辑 Modal：

| 字段 | 规则 |
|---|---|
| `name` | 必填，≤64（重名 `CONFLICT` → toast） |
| `area` | 必填，≤128 |
| `note` | 可选，≤255 |

- 启用/停用：`PUT /{id}/active {active}`；停用确认文案“停用后不可被新订单选择，已有订单不受影响”；启用/停用即时刷新，学生端发送/修改约定的面交点选择重取后不再包含停用点。
- 列表含停用项（筛选：全部/启用/停用）。

### 3.4 公告管理 `/admin/platform/notices`

- 列表（表格）：标题、内容（摘要两行）、当前版本标签（`isCurrent` → “当前生效”高亮）、发布人、发布时间。
- 发布公告按钮 → Modal：

| 字段 | 规则 |
|---|---|
| `title` | 必填，≤128 |
| `content` | 必填（TextArea，全文） |
| `effectiveFrom` / `effectiveTo` | 可选日期时间（按接口契约传入） |

- 发布确认文案：“发布后旧版本立即失效；学生端首页展示最新版本，新订单按约定时点快照记录。”
- 发布成功：刷新列表（新版为 `isCurrent`）；toast“已发布，学生端刷新后可见”。

### 3.5 审计日志 `/admin/audit-logs`

- 筛选栏：操作人（用户搜索选择 → `actorId`）、动作 `action`（输入，如 `FILE_SENSITIVE_VIEW`）、时间区间 `from`/`to`。
- 表格列：时间、操作人（昵称）、动作 `action`、对象类型 `targetType`、对象 ID `targetId`、原因 `reason`。
- 只读、服务端分页；`details` 字段不在列表展示（JSON 载荷），如需查看以时间 + 操作人 + 动作定位（本期不做详情展开）。
- 空状态说明“暂无审计记录”。

## 4. 验收点

- 两个台账页 `from`/`to` 必填：未选择时查询按钮禁用；导出范围与页面筛选一致，单次 ≤10000 行（超限后端 `VALIDATION_ERROR` → toast）。
- 款项台账中押金行独立可辨，页面无任何“收入合计”混入押金/货款；订单号可跳转订单监控详情。
- 服务台账收入行只读；手工录入仅 EXPENSE，凭证或说明至少其一；录入后运营统计的平台收支块出现成本。
- CSV 导出：浏览器成功下载，文件名含类型与区间；导出动作在审计日志可查（操作人、类型、范围）。
- 面交点停用后：学生端发送/修改约定的面交点列表不再出现；已有订单详情仍显示原面交点名称。学生自行填写的自定义地点是纯文本，不受平台面交点启停影响。
- 公告发布后旧版失效：列表仅一条“当前生效”；学生端首页重取后展示新版。
- 审计日志可按操作人/动作/时间组合筛选；敏感文件查看（`FILE_SENSITIVE_VIEW`）记录可检索。
