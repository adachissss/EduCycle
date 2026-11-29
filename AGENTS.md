### 项目定位与推进方式
- EduCycle 是面向 Java 后端岗位的主力面试项目，以校园闲置物品租售业务为基础，后端采用 Java 与 Spring Boot。
- 围绕真实业务逐步完善业务开发、分布式与稳定性、AI 后端集成和 AI 辅助开发能力；面试材料只描述实际实现并验证的能力。
- 小步推进，每次聚焦一个明确目标，讲清原理、改动范围和验证方式；讨论阶段只讨论，不自动扩展到后续阶段或整套架构改造。

### 项目任务要求
1.通过git进行版本管理，阶段性提交，分模块提交，禁止一次性提交所有的内容
2.项目整体要求简洁，目录区分明确，代码解耦
3.项目无需进行任何hash校验，不需要进行复杂的生产性测试,保证模块功能正常运行
4.项目中，生成的文档禁止包含历史，过去的描述，仅描述当前现在最新状态，禁止有历史包袱，有历史遗留的文档会导致腐烂
5.我仅负责项目的代码编写，不需要承担过多的任务

### 服务启动与局域网访问
- 一键启动/停止/状态：`./deploy/start.sh`（`stop` / `status` / `stop-all`）。幂等；后端 jar 落后源码时自动重新打包。启动、停止和状态查询按端口与进程工作目录识别本项目服务，其他项目占用端口时明确提示，停止操作跳过其他项目。日志在 `deploy/logs/`。
- 端口：学生端 5183、管理端 5184、后端 8080（健康检查 `/actuator/health`）、PostgreSQL 5432（docker 容器 `educycle-postgres`）。
- 前端以 `--host` 启动（绑定所有网卡）：局域网设备（同一 Wi-Fi）用本机 Wi-Fi IP 直接访问 `http://<本机IP>:5183/`、`http://<本机IP>:5184/admin/`。本机 Wi-Fi IP 用 `ip -4 -o addr show` 查（wlp 接口）。CDP 调试口 9222 保持仅本机。
- 局域网 403 的两个来源（均已配置）：① Vite dev server 的 Host 校验——vite.config 中 `server.allowedHosts: true`（IPv6/主机名不放行会 403）；② 后端 CORS——`SecurityConfig` 用 `setAllowedOriginPatterns` 放行 5183/5184 端口的任意主机（浏览器经 Vite 同源反代请求 `/api` 时仍携带页面 Origin，局域网 IP 不放行会 403）。
- 局域网走 HTTP 属**非安全上下文**：`crypto.randomUUID` 等安全上下文 API 在局域网 IP 下不存在（localhost 下正常），会令组件崩溃白屏。前端生成客户端唯一 ID 一律用 `@educycle/shared` 的 `newId()`，勿直接调 `crypto.randomUUID`。

### 前端 UI 验证（所有 agent 通用）
统一用全局安装的 Playwright CLI + 系统 Chrome（`npm i -g playwright`，已装，版本见 `npx playwright --version`），不引入项目依赖。

- **截图/验证脚本**：`frontend/scripts/ui-shot.mjs`，自动 API 登录注入会话（测试账号密码统一 `Test123456`：`stu_smoke`/`stu09test` 学生、`admin` 管理员、`rev2` 审核员）。
  ```bash
  NODE_PATH=$(dirname $(dirname $(which node)))/lib/node_modules \
    node frontend/scripts/ui-shot.mjs --app student --path /items --shot /tmp/x.png --wait '.item-card' --console
  ```
  参数：`--app <student|admin>`、`--path`、`--shot`（必填）、`--user`、`--full-page`、`--wait <selector>`、`--console`（有 console 错误则退出码 1）。
- **两种模式**：
  - 默认无头：自动起临时 Chrome，验证完即关，不干扰用户。
  - `--cdp http://127.0.0.1:9222`：接管已开调试端口的活 Chrome（可见窗口，实时可看）。
- **启动可接管的 Chrome**：`./deploy/chrome-cdp.sh`（`status` / `stop`）。Chrome 136+ 要求调试端口必须配非默认 `--user-data-dir`，脚本自动用主 profile 的副本 `~/.config/chrome-debug-profile`（首次自动复制，主 profile 不受影响）。
- **注意**：裸 `npx playwright screenshot` 不能带 `--channel` 于子命令前（会报用法错误），选项须写在子命令后；本项目脚本已封装，优先用脚本。
