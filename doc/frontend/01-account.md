# 校循环 AI 前端 · 01 账号与登录模块

阶段 A。覆盖范围：学生端登录/注册/凭证改密、我的资料、校园认证页；管理端登录；应用启动与会话流程（恢复令牌、刷新、退出、账号状态处理）。

边界：本模块只负责身份与认证状态。业务级能力限制（发布、下单、发消息）由各业务页面按后端返回的 `VERIFICATION_REQUIRED` / `SANCTION_BLOCKED` 展示提示，不在此重复判断；处罚详情入口在 [08](08-governance.md)。

## 1. 页面与路由

| 路由 | 页面 | 登录要求 | 入口 |
|---|---|---:|---|
| `/login` | 登录 | 否 | 未登录私有路由自动跳转（带回跳） |
| `/register` | 注册 | 否 | 登录页链接 |
| `/recovery` | 凭证改密 | 否 | 运营线下发放（独立访问） |
| `/profile` | 我的资料 | 是 | LeftBar 底部用户卡 |
| `/verification` | 校园认证 | 是 | 首页状态横幅、资料页、403 提示 |
| `/admin/login` | 管理端登录 | 否 | 管理端未登录自动跳转 |

## 2. 接口使用

| 接口 | 使用位置 |
|---|---|
| `POST /api/v1/auth/captcha` | 登录页（触发后）/ 注册页（CaptchaField 组件） |
| `POST /api/v1/auth/register` | 注册页 |
| `POST /api/v1/auth/login` | 登录页（两端同一接口，按 role 分流） |
| `POST /api/v1/auth/refresh` | API 层 401 自动刷新（00 §6） |
| `POST /api/v1/auth/logout` | 资料页、TopBar 用户菜单 |
| `POST /api/v1/auth/recovery/apply` | 改密页 |
| `GET /api/v1/me` | 应用启动、资料页 |
| `PATCH /api/v1/me` | 资料页（昵称、头像） |
| `GET /api/v1/verifications/me` | 认证页 |
| `POST /api/v1/verifications` | 认证页提交 |
| `POST /api/v1/files`（purpose=avatar / verification_proof） | 资料页、认证页 |

## 3. 页面设计

### 3.1 登录页 `/login`（管理端 `/admin/login` 同构）

- 布局：居中卡片（max-width 380px），产品名 + 标题（管理端标题“管理端登录”）。无 AppShell。
- 表单（RHF + Zod）：

| 字段 | 规则 |
|---|---|
| 用户名 | 3–32 位 `[a-zA-Z0-9_]` |
| 密码 | 8–64 位 |
| 验证码 | 条件显示（见下），4 位数字 |

- 验证码（`CaptchaField` 共享组件，见 00 §9）：初始不显示；`UNAUTHENTICATED` 且 `details.captchaRequired === true`（账号连续 3 次密码失败）后显示；`scene=LOGIN` 且带当前用户名（用户名变化自动换图）；点击图片或“换一张”重新获取（答案清空、其他输入保留）；提交时附带 `captchaId/captchaAnswer`。
- 提交流程：`login` → 保存 `{accessToken, refreshToken, accessExpiresAt}` 到本端 session 键 → `GET /me` → 按 `role` 分流：
  - `STUDENT` → `/home`；
  - `REVIEWER` / `ADMIN` → `/admin/`；
  - 管理端登录页遇到 `STUDENT`：toast“当前为学生账号，请使用学生端”并留在登录页。
- 错误分支：
  - `UNAUTHENTICATED` → 表单顶部通用提示“用户名或密码错误”（不区分原因）；`details.captchaRequired=true` 时同时显示验证码字段。
  - `CAPTCHA_REQUIRED` / `CAPTCHA_INVALID` / `CAPTCHA_EXPIRED` → 换一张图重填（保留用户名/密码输入），表单顶部提示对应 message。
  - `RATE_LIMITED` → toast（message 含限流说明；默认 0=不限，启用正值时按账号+客户端隔离）。
  - 账号停用（message“账号已停用”）→ 表单顶部提示。
- 链接：注册页入口；管理端登录页提供“返回学生端”链接（`/login`）。

### 3.2 注册页 `/register`

- 表单：

| 字段 | 规则 |
|---|---|
| 用户名 | 3–32 位 `[a-zA-Z0-9_]` |
| 密码 | 8–64 位，与确认密码一致 |
| 昵称 | 1–32 位 |
| 验证码 | 常显（`CaptchaField`，`scene=REGISTER`），4 位数字，提交必带 |

- 提交：`register` → 成功后本页切换为结果态“账号创建成功”+ 两个按钮（去登录 / 留在本页）；不假设注册返回登录令牌。
- 错误分支：`USERNAME_TAKEN` → 用户名字段错误 + 验证码换图（已消费的图作废）；`CAPTCHA_REQUIRED` / `CAPTCHA_INVALID` / `CAPTCHA_EXPIRED` → 换图重填、其余输入保留；`VALIDATION_ERROR` → 按 message 定位首个失败字段；`RATE_LIMITED` → toast（默认 0=不限）。
- 注册后默认 `authStatus = UNVERIFIED`：登录进入首页后由首页横幅提示去认证。

### 3.3 凭证改密页 `/recovery`

- 表单：恢复凭证 `credential`（后台签发、24 小时有效、单次使用，长文本输入）、新密码、确认新密码。
- 提交：`recovery/apply` → 成功后：清除本端本地会话（若存在）→ toast“密码已修改，请使用新密码登录”→ `/login`。
- 错误：失败统一 `REFRESH_TOKEN_INVALID` → 表单顶部提示“凭证无效、已过期或已使用”；凭证不持久化、不回填。

### 3.4 应用启动与会话

- 启动顺序（`main.tsx`）：读本地 token → 有 token：并行发起 `GET /me`（401 走刷新队列，见 00 §6）→ 填充 session store → 渲染 AppShell；无 token：匿名态渲染。
- 公开路由（login/register/recovery、admin/login）不调用 `/me`。
- 刷新失败（`REFRESH_TOKEN_INVALID` 或刷新 401）：清 token 与 Query 缓存 → 登录页（带原路径回跳）；同一时刻多个 401 只触发一次刷新（00 §6 刷新队列）。
- `accountStatus` 全局处理（登录后常驻）：
  - `SUSPENDED`：TopBar 下方常驻横幅“账号暂停中：新发布与下单受限，履约与申诉仍可用”+ 入口 `/sanctions`。
  - `DISABLED`：受限页（AppShell 内替换 Main 默认内容）：展示账号已停用说明，保留只读入口（我的订单、我的案件、消息），其余菜单禁用并 tooltip“账号已停用”。
- `authStatus` 提示在首页横幅完成（03），本模块不重复。
- 退出：调 `logout`（携带 refreshToken；请求失败也继续）→ 清 token、Query 缓存、session store → 本端登录页。

### 3.5 我的资料 `/profile`

- 数据：`GET /me`（session store 已有，进入页面重取一次）。
- 内容分区（白卡片，圆角 16，最大宽度 880）：
  1. 用户卡：头像（88px 圆形，点击更换，下方“更换头像”入口，停用账号不可改）、用户名（只读文字）、昵称（Input 1–32 位，右侧独立保存按钮，间距 10）。
  2. 账号状态：统一信息行（左侧次级文字标签 + 右侧值，行高 ≥48，浅色分隔线）：认证状态 `authStatus`（`StatusTag` + 去认证入口 → `/verification`）、账号状态 `accountStatus`、用户角色 `role`（文字）、活跃处罚摘要（→ `/sanctions`）。
  3. 公开评价：信息行内文字链接“查看我的评价” → `/users/{me.id}/reviews`（页面在 10）。
- 编辑：
  - 昵称：Input（1–32 位）→ `PATCH /me {nickname}` → 成功后刷新 session store 与资料页。
  - 头像：选图（jpg/png/webp，≤2MB）→ `POST /files`（purpose=`avatar`）→ `PATCH /me {avatarFileId}`。
- 退出登录：底部轻量危险操作（红色文字按钮 + 图标），保留原有退出流程。

### 3.6 校园认证 `/verification`

- 数据：`GET /verifications/me`；按 `status` 渲染四种视图：

| status | 视图 |
|---|---|
| `UNVERIFIED` | 提交表单 |
| `REJECTED` | 驳回原因横幅（`reason`）+ 证明图预览 + 重新提交表单 |
| `PENDING` | 待审核卡：姓名、学号（脱敏）、提交时间、证明图预览；说明“审核结果将通过通知提醒” |
| `VERIFIED` | 已通过卡：姓名、学号（`studentNoMasked`）、提交/审核时间 |

- 提交表单（RHF + Zod）：

| 字段 | 规则 |
|---|---|
| 姓名 `fullName` | 1–32 位 |
| 学号 `studentNo` | 1–32 位 |
| 证明图 `proofFileId` | `FileUpload` purpose=`verification_proof`，1 张（标签“证明图（学生证 / 校园卡 / 学信网学籍证明截图）”，说明文案“支持学生证、校园卡或学信网学籍证明截图，提交后由平台审核”）；提交前提示遮挡无关个人信息 |

- 提交：`POST /verifications` → 成功后切换到 PENDING 视图（重取 `verifications/me`）。
- 错误分支：
  - `CONFLICT`（已认证再提交）→ toast + 切换 VERIFIED 视图。
  - `RATE_LIMITED` → toast（message；认证提交限流默认 0=不限）。
  - `VALIDATION_ERROR` → 字段定位。
- 隐私：学生号一律展示 `studentNoMasked`（接口返回的脱敏值），不在卡片与预览中展示完整学号；完整学号仅出现在管理端审核页（02）。

## 4. 验收点

- 两端可独立登录、退出；无 token 访问私有路由跳登录并可回跳；同域下学生端/管理端会话互不覆盖。
- 401 触发一次刷新并成功重放原请求；刷新失败清会话回登录页；多标签并发 401 不重复刷新。
- 学生账号登录管理端被提示并留在登录页；管理员账号登录学生端自动进入 `/admin/`。
- 注册 → 登录 → 提交认证 →（管理端）通过 → 重取 `/me` 显示 `VERIFIED`；驳回后展示原因并可换证明重提。
- 改密后旧 refresh 全部失效：旧标签页下一请求 401 → 清会话；credential 一次性，二次使用失败。
- `SUSPENDED` 横幅常驻且保留订单/会话/申诉入口；`DISABLED` 受限页只读、写入口禁用。
- 头像更换、昵称修改立即在 LeftBar 用户卡与资料页生效；退出后本地无残留 token。
