# 校循环 AI 前端 · 07 交接单模块

- 归还时间/地点以订单 `schedule` 的生效值为准（双方确认“归还变更”后更新）；存在待确认归还变更时不能提交归还交接。

覆盖范围：交接单页（出售交接 `SALE`、租出交接 `RENT_OUT`、归还验收 `RETURN`：模板加载、AI 补充检查项、检查项表单、照片/视频、归还后物品状态、线下结算声明、提交/修订/确认、版本规则展示）。

边界：修订与确认规则、押金等式由后端执行（`VALIDATION_ERROR`）；前端只展示与触发，动作后重取。款项线下处理，平台不经手：交接单是唯一的线下结算留痕入口（结算声明随交接单提交），订单详情只展示说明文案。

## 1. 路由

| 路由 | 端 | 登录要求 | 说明 |
|---|---|---:|---|
| `/orders/:id/handover/:kind` | 学生 | 是 | 交接单页；`kind ∈ SALE / RENT_OUT / RETURN`；`?focus=confirm` 表示从订单详情“确认交接单”进入，自动滚动到确认操作栏 |

管理端不单独提供交接页：在订单监控详情（06 §3.4）内只读展示全部修订、附件与确认明细。

## 2. 接口使用

| 接口 | 使用位置 |
|---|---|
| `GET /api/v1/handovers/template?orderId=&kind=` | 交接单页加载模板 |
| `GET /api/v1/orders/{id}/handovers` | 交接单页、订单详情交接区 |
| `GET /api/v1/handovers/{id}` | 交接单页加载既有交接单（表单回填/只读展示） |
| `POST /api/v1/orders/{id}/handovers` | 提交 / 修订交接单（含 `settlementSummary`） |
| `POST /api/v1/handovers/{id}/confirm` | 对方确认 |
| `POST /api/v1/ai/tasks`（HANDOVER_CHECKLIST） | AI 补充检查项（12 §3.5） |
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
| 检查项 | 每项一行：文案 + 结果选择（OK 无异常 / BAD 有异常 / NA 不适用）+ 备注（选 BAD 时展开输入，≤200） | 固定项与 AI 建议项均选填；初始无默认结果，未选择显示“未检查”，已选结果可清除；只提交已选择的项目 |
| 物品瑕疵 | TextArea（`flaws`，≤500） | 预填模板 `defects` 提示（商品发布时瑕疵描述）供参考 |
| 配件核对 | Checkbox 列表（模板 `accessories`，来自商品配件） | 逐项勾选“在/不在” |
| 物品状态（仅 RETURN 物主提交） | Radio：`AVAILABLE` 归还后可再次出租 / `OFF_SHELF` 待清洁或维修 | 必填（前端提示“请选择归还后物品状态”+ 后端校验） |
| 线下结算（见下） | Checkbox + 押金明细（RETURN 且押金>0） | 提交前校验（见下） |
| 备注 | TextArea（`note`，≤500） | 可选 |
| 照片 | `FileUpload` purpose=`handover_photo`，≤9 张，单张 ≤5MB | 选填，可不上传；可删除 |
| 视频 | `FileUpload` purpose=`handover_video`，≤2 个，单个 ≤50MB（mp4/mov/webm） | 选填，可不上传；上传进度显示，失败可重试 |

**线下结算声明**（`settlementSummary`，随交接单提交）：

- 所有 kind 显示“线下款项处理（必填）”，必勾选“确认款项已线下处理”（`offlineSettled`）。未勾选时提交会滚动到该区块，在确认框下方提示“请勾选‘确认款项已线下处理’”。
- 仅 `RETURN` 且物主提交且订单押金 > 0 时追加押金明细：退还押金（元，InputNumber，上限=押金）+ 扣减押金（元，上限=押金−退还）+ 提示“押金合计 ¥X，退还+扣减需与之一致”；扣减 > 0 时扣减原因必填（≤200 字）。
- 前端校验等式 `退还 + 扣减 = 押金`（±1 分）；押金明细不完整时在对应区块内提示填写要求。后端同规则（不等 → `VALIDATION_ERROR`）。
- 修订回填：从 `detail.settlementSummary` 还原（分转元）。
- 只读展示：`settlementSummary` 存在时渲染“款项已线下处理”成功标签 + 退还押金 ¥X + 扣减押金 ¥Y（扣减原因）；SALE/RENT_OUT 或 0 押金仅显示已处理标签。

- `shootHints`（AI 或模板拍摄提示）显示为表单上方提示条（可关闭）。
- 提交：`POST /orders/{id}/handovers`（`{kind, checklist:[{label,result,note?}], flaws, accessories, fileIds[], note, itemState?, settlementSummary:{offlineSettled, depositRefundCents?, depositDeductionCents?, deductionReason?}}`）→ 201 → toast“交接单已提交，已自动确认”→ 刷新页面与订单详情。
- 修订（我已提交、对方未确认时）：同一表单回填当前修订内容，顶部提示“修订后生成新版本，对方需重新确认”→ 提交即新 revision。

**状态展示**（按最新修订 `status` 与确认情况）：

| 状态 | 展示 |
|---|---|
| 我提交、对方未确认 | 表单只读化 + 黄色横幅“等待对方确认”；我可见“修订”入口（对方未确认前提下） |
| 对方提交、待我确认 | 只读检查项列表 + 附件预览 + “确认交接单”按钮（确认 Modal“确认后交接内容冻结，双方不可再修订。”） |
| 双方确认（CONFIRMED） | 只读 + 绿色横幅“双方已确认，交接内容冻结”；“发现新问题可通过订单纠纷或款项异议处理。” |
| 存在历史修订（SUPERSEDED） | 版本列表（revision、提交人、时间、状态）可查看，默认最新 |
| 阶段不符进入（订单已不在可交接阶段） | 顶部黄色横幅“当前订单阶段不允许该交接”+ 返回订单详情按钮，表单禁用 |

- 确认动作：`POST /handovers/{id}/confirm`：
  - 成功 → 刷新（对方确认齐全时阶段推进/完成判定由后端完成，页面重取订单）；
  - `HANDOVER_REVISION_CHANGED` → toast“交接单已被修订，请确认最新版本”→ 重新加载最新 revision；
  - `HANDOVER_STAGE_MISMATCH` → toast“当前订单阶段不允许该交接”→ 重取订单详情。
- 附件预览：照片网格（`FileImage` 点击放大）、视频内嵌 `<video>`（object URL，页面卸载释放）；视频加载失败给重试。

**底部固定操作栏**：提交/修订/确认按钮统一放在页面底部的 sticky 操作栏（白底 + 顶部阴影，`position: sticky; bottom: 0`），手机无需滚到页尾即可操作：

| 我的处境 | 操作栏按钮 |
|---|---|
| 未提交、可提交 | 提交交接单（实心 primary + large + 图标） |
| 已提交、对方未确认 | 修订交接单（default） |
| 编辑修订中 | 取消修订（default）+ 提交修订（新版本）（primary + large） |
| 对方提交、待我确认 | 确认交接单（primary + large + 图标，Popconfirm 冻结提示） |

- 从订单详情“确认交接单”进入（`?focus=confirm`）时，页面加载后自动平滑滚动到该操作栏并显示顶部黄色提示“对方已提交交接单，等待你确认”。

## 4. 验收点

- 三种 kind 按订单阶段出现正确入口（出售待交接 → SALE；租赁待交接 → RENT_OUT；租赁租出/待归还 → RETURN）；阶段不符进入显示提示且不可提交。
- 模板固定项完整展示且不可被 AI 覆盖；AI 项带标签、失败不影响固定项。
- 固定检查项与 AI 建议项均可留空，未选择明确显示“未检查”；选择“无异常”后能记录结果，清除后恢复未检查。检查项全部留空、不上传照片及视频也可提交，提交后未填写项仍显示“未检查”。
- 提交人自动确认；对方确认前可修订（新 revision），旧版本及其确认行可查但不沿用；`HANDOVER_REVISION_CHANGED` 触发重新加载最新版本。
- 双方确认后冻结：无再修订入口；发现问题走订单纠纷入口提示。
- 结算声明：未勾选“确认款项已线下处理”不能提交；RETURN 押金>0 时退还+扣减与押金不等、扣减无原因均被拒；后端 `VALIDATION_ERROR` 时页面展示 message 并保留表单。
- RETURN 交接单物主未选 `itemState` 不能提交；完成后商品可用状态与其一致（商品侧重取可见）。
- 视频 ≤50MB 校验、照片/视频鉴权预览、页面离开释放 object URL；后台订单详情可见全部修订、附件与结算声明。
- 提交/修订/确认入口固定在底部操作栏，手机首屏可达；从详情页“确认交接单”进入时自动定位到确认栏。
