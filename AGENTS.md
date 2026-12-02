# EduCycle 项目指南

## 项目约定

- EduCycle 是面向 Java 后端岗位的校园闲置物品租售项目，后端使用 Java 和 Spring Boot。
- 每次聚焦一个目标，讲清原理、改动范围和验证方式。讨论阶段只讨论。以真实业务逐步练习分布式与稳定性、AI 集成和 AI 辅助开发，面试材料只写实际实现并验证的能力。
- Git 按阶段和模块提交。保持目录清晰、代码解耦。验证以功能可用为准，省去项目额外的哈希校验和复杂生产测试。文档只描述当前实现，项目负责人的工作以代码为主。

## 本地开发

- [项目概览](doc/requirements-architecture.md)包含启动命令、端口、局域网访问和文档入口。启动脚本根据进程目录识别本项目服务，并在后端产物过期时重新打包。
- 局域网前端使用 Vite 的 Host 放行和后端 CORS 开发端口规则。客户端 ID 统一使用 `@educycle/shared` 的 `newId()`，支持局域网 HTTP。

## 前端验证

用全局 Playwright 和系统 Chrome。截图脚本可以自动登录。测试账号为学生 `stu_smoke` 和 `stu09test`、管理员 `admin`、审核员 `rev2`，密码均为 `Test123456`。

```bash
NODE_PATH="$(dirname "$(dirname "$(command -v node)")")/lib/node_modules" \
  node frontend/scripts/ui-shot.mjs --app student --path /items --shot /tmp/x.png --wait '.item-card' --console
```

脚本默认无头运行。用 `./deploy/chrome-cdp.sh` 启动带独立 profile 的 Chrome 后，可传 `--cdp http://127.0.0.1:9222` 验证可见窗口。调试端口仅绑定本机。
