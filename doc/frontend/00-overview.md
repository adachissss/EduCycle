# EduCycle 前端

学生端和管理端各为一个 React SPA，共用后端 [API](../api.md)。启动命令和访问地址见[项目概览](../requirements-architecture.md)。

| 模块 | 页面 |
|---|---|
| [账号](01-account.md) | 登录、注册、凭证改密、资料和校园认证 |
| [后台管理](02-admin-base.md) | 工作台、用户管理和认证审核 |
| [首页](03-home.md) | 学生端首页 |
| [商品](04-catalog.md) | 列表、发布、审核和品类配置 |
| [消息](05-messaging.md) | 会话、聊天、未读、通知和监管 |
| [订单](06-order.md) | 约定、订单详情、取消和订单监控 |
| [交接](07-handover.md) | 交接凭证和线下结算声明 |
| [治理](08-governance.md) | 举报、案件、处罚和申诉 |
| [求租](09-demand.md) | 发布、浏览、审核和匹配 |
| [评价和报表](10-review-report.md) | 评价、治理和运营统计 |
| [台账和平台](11-ledger-platform.md) | 台账、导出、面交点、公告和审计 |
| [AI](12-ai.md) | AI 入口、任务进度和后台监控 |

## 1. 应用

`apps/student` 为学生端，`apps/admin` 为管理端。两端在页面场景和路由中区分权限，使用同一后端校验资源与动作。

## 2. 技术栈

TypeScript、React、Vite、Ant Design 和 React Router。查询状态使用 TanStack Query，会话使用 Zustand。依赖由 pnpm workspace 管理。

## 3. 工程结构

| 目录 | 职责 |
|---|---|
| `apps/student/src/`、`apps/admin/src/` | `App.tsx` 定义路由，`layout/` 提供布局，`features/` 按业务组织页面 |
| `packages/api/` | Axios 客户端、接口方法、请求与响应类型 |
| `packages/shared/` | 两端共用的组件、领域文案、金额与日期格式化、客户端 ID |

## 4. 布局

两端通过 AppShell 渲染侧边导航和内容区。学生端窄屏通过抽屉打开导航。各业务页面的按钮和表单见对应模块文档。

## 5. 路由与访问

开发环境 Vite 接受局域网 Host，将 `/api/` 转发至后端 `8080`。后端 CORS 放行开发端口 `5183` 和 `5184`。云端 Nginx 将 `/` 和 `/admin/` 分别回退到对应 SPA，`/api/` 保留后端响应。管理路由校验后台角色。

## 6. API 客户端与错误处理

共享客户端向请求附加 Bearer 令牌，保留服务端的 `code`、`message` 和 `traceId`。同页并发 401 共享一次令牌刷新，同端标签页用 `BroadcastChannel` 同步刷新结果。刷新成功后重试挂起请求，失败时清会话并返回登录页。

## 7. 数据与格式

- ID 用字符串。局域网 HTTP 下生成客户端 ID 使用 `@educycle/shared` 的 `newId()`。
- 金额以分传输、以元显示。时间点按本地时间展示，租期按日期输入。
- 受保护图片和视频通过文件 API 以 Blob 读取。组件在替换或卸载时释放对象 URL。

## 8. 查询与轮询

操作成功后使相关 TanStack Query 查询失效。聊天详情可见时每 3 秒按 `afterId` 补读，历史按 `beforeId` 翻页。学生端聊天未读数每 15 秒刷新，通知角标每 30 秒刷新。AI 任务轮询和交接倒计时见各模块文档。

## 9. 公共组件

共享包提供 `CaptchaField`、`ItemCard`、`FileUpload`、文件预览、`AiTaskPanel`、`StatusTag` 和通用反馈状态。业务按钮根据 `allowedActions` 展示。

## 10. 会话

学生端与管理端分别使用 `educycle.student.session`、`educycle.admin.session` 存储令牌。应用启动时请求 `GET /me` 恢复身份。登出清除会话及查询缓存。
