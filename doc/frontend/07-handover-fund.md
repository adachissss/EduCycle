# 校循环 AI 前端 · 07 交接单与款项模块

阶段 C/D。覆盖范围：交接单页（出售交接 `SALE`、租出交接 `RENT_OUT`、归还验收 `RETURN`：模板加载、AI 补充检查项、检查项表单、照片/视频、提交/修订/确认、版本规则展示）；款项区（嵌入订单详情：列表、声明/确认/异议/解决/撤回、协商新增款项、押金结算展示）。

边界：修订与确认规则、结清判定、押金等式由后端执行；前端只展示与触发，动作后重取。款项文案纪律：只出现“我已线下支付 / 我已线下收到 / 双方已确认”，不出现“平台到账”；押金与商品货款分开展示，不合并为任何收入合计。

## 1. 路由

| 路由 | 端 | 登录要求 | 说明 |
|---|---|---:|---|
| `/orders/:id/handover/:kind` | 学生 | 是 | 交接单页；`kind ∈ SALE / RENT_OUT / RETURN` |
| （款项区无独立路由） | 学生 | 是 | 订单详情内区块（06 §④） |

管理端不单独提供交接/款项页：在订单监控详情（06 §3.5）内只读展示全部修订、附件与确认明细。

## 2. 接口使用

| 接口 | 使用位置 |
|---|---|
| `GET /api/v1/handovers/template?orderId=&kind=` | 交接单页加载模板 |
| `GET /api/v1/orders/{id}/handovers` | 交接单页、订单详情交接区 |
| `GET /api/v1/handovers/{id}` | 交接单页加载既有交接单（表单回填/只读展示） |
| `POST /api/v1/orders/{id}/handovers` | 提交 / 修订交接单 |
| `POST /api/v1/handovers/{id}/confirm` | 对方确认 |
| `POST /api/v1/ai/tasks`（HANDOVER_CHECKLIST） | AI 补充检查项（12 §3.5） |
| `GET /api/v1/orders/{id}/funds` | 款项区 |
| `POST /api/v1/orders/{id}/funds` | 协商新增款项 |
| `POST /api/v1/funds/{id}/declare` / `confirm` / `dispute` / `resolve` / `withdraw` | 款项操作 |
| `POST /api/v1/files`（purpose=handover_photo / handover_video） | 交接附件上传 |

## 3. 页面设计

### 3.1 交接单页 `/orders/:id/handover/:kind`

**加载**（并行）：订单详情（取 `stage` 与身份）→ 模板 `GET /handovers/template?orderId&kind`（`baseChecklist`、`defects`、`accessories`、`aiExtraItems`、`shootHints`）→ 该 kind 最新交接单（`GET /orders/{id}/handovers` 取 kind 最新 → `GET /handovers/{id}` 取详情）。

**AI 补充检查项**（12 §3.5，物主视角、首次提交前）：

- “AI 补充检查项”按钮：创建 `HANDOVER_CHECKLIST` 任务（`{itemId, handoverKind: kind}`）→ `AiTaskPanel` 轮询 → 成功后重取模板（`aiExtraItems`/`shootHints` 由接口合并返回）。
- AI 项在检查项列表中以“AI 建议”标签展示；模板固定项（`baseChecklist`）不受影响、不可被 AI 替代。
- 任务失败/未配置：按钮可再次点击；无 AI 项时仅固定模板，不阻塞提交。

**表单**（我可提交/修订时；否则只读）：

| 区块 | 内容 | 规则 |
|---|---|---|
| 检查项 | 每项一行：文案 + 结果选择（OK 无异常 / BAD 有异常 / NA 不适用）+ 备注（选 BAD 时展开输入，≤200） | 固定项 + AI 建议项；至少完成全部固定项（UI 校验：无未选结果项） |
| 物品瑕疵 | TextArea（`flaws`，≤500） | 预填模板 `defects` 提示（商品发布时瑕疵描述）供参考 |
| 配件核对 | Checkbox 列表（模板 `accessories`，来自商品配件） | 逐项勾选“在/不在” |
| 备注 | TextArea（`note`，≤500） | 可选 |
| 物品状态（仅 RETURN 物主提交） | Radio：`AVAILABLE` 归还后可再次出租 / `OFF_SHELF` 待清洁或维修 | 必填（后端校验） |
| 照片 | `FileUpload` purpose=`handover_photo`，多张（建议 ≤9，单张 ≤5MB） | 顺序可调、可删 |
| 视频 | `FileUpload` purpose=`handover_video`，建议 ≤2 个，单个 ≤50MB（mp4/mov/webm） | 上传进度显示；失败可重试 |

- `shootHints`（AI 或模板拍摄提示）显示为表单上方提示条（可关闭）。
- 提交：`POST /orders/{id}/handovers`（`{kind, checklist:[{label,result,note?}], flaws, accessories, fileIds[], note, itemState?}`）→ 201 → toast“交接单已提交，已自动确认”→ 刷新页面与订单详情。
- 修订（我已提交、对方未确认时）：同一表单回填当前修订内容，顶部提示“修订后生成新版本，对方需重新确认”→ 提交即新 revision。

**状态展示**（按最新修订 `status` 与确认情况）：

| 状态 | 展示 |
|---|---|
| 我提交、对方未确认 | 表单只读化 + “等待对方确认”；我可见“修订”入口（对方未确认前提下） |
| 对方提交、待我确认 | 只读检查项列表 + 附件预览 + “确认交接单”按钮（确认 Modal） |
| 双方确认（CONFIRMED） | 只读 + 绿色横幅“双方已确认，交接内容冻结”；发现新问题提示“可通过订单纠纷或款项异议处理” |
| 存在历史修订（SUPERSEDED） | 版本列表（revision、提交人、时间、状态）可查看，默认最新 |

- 确认动作：`POST /handovers/{id}/confirm`：
  - 成功 → 刷新（对方确认齐全时阶段推进/完成判定由后端完成，页面重取订单）；
  - `HANDOVER_REVISION_CHANGED` → toast“交接单已被修订，请确认最新版本”→ 自动加载最新 revision；
  - `HANDOVER_STAGE_MISMATCH` → toast“当前订单阶段不允许该交接”→ 重取订单详情。
- 附件预览：照片网格（`FileImage` 点击放大）、视频内嵌 `<video>`（object URL，页面卸载释放）；视频加载失败给重试。
- 阶段不符的进入路径（如订单已不在可交接阶段）：页面顶部提示 + 返回订单详情按钮，表单禁用。

### 3.2 款项区（订单详情内，06 §④）

**列表**（`GET /orders/{id}/funds`，每笔一行卡片）：

- 行内容：款项类型文案（货款 / 租金 / 押金 / 退还押金 / 服务费 / 调整）、金额（元）、付款人 → 收款人（昵称）、结算方式文案（现金 / 当面扫码直付 / 其他线下 / 押金抵扣）、收取时点（面交时 / 归还时）、备注（note，如有）、`againstFundId`（抵扣时显示“抵扣：押金 ¥x”）。
- 状态与操作（按我的身份 + 行状态）：

| 行状态 | 展示 | 我可操作 |
|---|---|---|
| 未声明未确认 | “待线下支付” | 我是付款方 → “我已线下支付”（`declare`，note 可选）；我是收款方 → “我已线下收到”（`confirm`，note 可选） |
| 仅付款方声明 | “我已声明支付，等待对方确认” | 我是付款方且对方未确认 → “撤回声明”（`withdraw`，确认 Modal） |
| 仅收款方确认 | “对方已确认收到，等待我声明”（付款方视角） | 付款方 → “我已线下支付”；收款方已确认则不再操作 |
| 双方齐全 | 绿色“双方已确认” | 无（异议见下） |
| `disputed = true` | 红色“存在异议”+ 异议 note | 任一方 → “协商解决”（`resolve`，note 必填）；异议期间声明/确认按钮禁用（`FUND_STATE_CONFLICT` 时后端同样拒绝） |

- 操作后：刷新款项 + 订单详情（完成判定可能推进阶段）。
- `FUND_STATE_CONFLICT` → toast（message）+ 刷新。
- 异议（`dispute`）：任一方，“提出异议”按钮（note 必填）→ 成功后展示：全部确认行被清空（后端），界面提示“异议后需双方重新声明/确认”。

**协商新增款项**（入口按身份可见）：

| 类型 | 谁可创建 | 表单 |
|---|---|---|
| `DEPOSIT_RETURN` 退还押金 | 物主 | 金额（元，≤ 押金剩余可退）、结算方式、备注 |
| `ADJUSTMENT` 调整 | 付款方本人（自己承诺支付） | 金额（元）、收款方（固定对方）、结算方式、备注 |
| `SERVICE_FEE` 服务费 | 不可手动（仅系统按快照生成或 `AMOUNT_ADJUST` 变更产生） | — |

- 提交：`POST /orders/{id}/funds` → 成功刷新款项区。
- 押金余额超限（`FUND_SETTLEMENT_IMBALANCED`）→ toast“押金承诺金额超过实收押金，请调整金额”。
- 撤回（`withdraw`）：仅创建方、直接创建的 `ADJUSTMENT`/`DEPOSIT_RETURN`、对方未确认时可见。

**押金结算展示**（租赁订单 `depositCents > 0` 时，款项区上方汇总条）：

```
押金 ¥10.00：已确认退还 ¥0.00 + 已确认抵扣 ¥3.00，待处理 ¥7.00
```

- 数据来源：押金行 + `DEPOSIT_RETURN`/`DEPOSIT_OFFSET` 调整行的确认状态（前端按行状态汇总，展示口径与后端等式一致）。
- 未结清：附加提示“押金未全部结清，订单无法完成（退还 + 抵扣 = 实收押金）”。
- 押金 0：无押金行，显示“本单无押金”。

## 4. 验收点

- 三种 kind 按订单阶段出现正确入口（出售待交接 → SALE；租赁待交接 → RENT_OUT；租赁租出/待归还 → RETURN）；阶段不符进入显示提示且不可提交。
- 模板固定项完整展示且不可被 AI 覆盖；AI 项带标签、失败不影响固定项。
- 提交人自动确认；对方确认前可修订（新 revision），旧版本及其确认行可查但不沿用；`HANDOVER_REVISION_CHANGED` 触发重新加载最新版本。
- 双方确认后冻结：无再修订入口；发现问题走纠纷/款项异议入口提示。
- 单方声明 ≠ 结清：只有付款声明 + 收款确认同时存在才显示“双方已确认”；完成判定不提前。
- 押金部分退还 + 部分抵扣：汇总条与行状态一致；等式不满足时订单停留待结算并提示差额。
- 异议清空确认行，解决（resolve）后可重新声明/确认；`FUND_STATE_CONFLICT` 场景页面能刷新恢复。
- 视频 ≤50MB 校验、照片/视频鉴权预览、页面离开释放 object URL；后台订单详情可见全部修订与附件。
- RETURN 交接单物主未选 `itemState` 不能提交；完成后商品可用状态与其一致（商品侧重取可见）。
