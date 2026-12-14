# 旅游分享平台 (Travel Sharing Platform)

这是一个基于现代化技术栈构建的旅游心得分享与社交平台。用户可以发布旅游帖子、分享美图、记录地理位置，并与其他旅游爱好者进行社交互动。系统深度集成了 AI 助手，为用户提供智能化的旅游建议。

## 🌐 在线演示

本分支包含尚未发布的邮箱身份升级，不代表线上环境已运行当前提交。线上入口、部署约束和回滚方式见[部署设计](docs/superpowers/specs/2026-08-30-tencent-lighthouse-constrained-deployment-design.md)；不要把历史 HTTP 演示地址作为新身份流程的生产验收依据。

## 🚀 项目模块

项目采用前后端分离架构，包含以下核心模块：

- **`business`**: 后端核心业务模块，基于 Spring Boot 3 构建。
- **`admin`**: 后台管理系统前端，基于 Vue 3 + Vite + Ant Design Vue。
- **`web`**: 用户门户前端，基于 Vue 3 + Vite，提供响应式的用户体验。
- **[`gengerator`](gengerator/)**: MyBatis 代码生成工具，用于快速生成持久层代码。

## 🛠 技术栈

### 后端
- **核心框架**: Spring Boot 3.x
- **持久层**: MyBatis + MyBatis Generator
- **数据库**: MySQL 8.0 (核心业务), MongoDB (聊天记录存储)
- **缓存**: Redis（可失效的统计等派生数据，不是正式身份会话事实源）
- **AI 集成**: LangChain4j (支持流式对话与外部大模型调用)
- **工具库**: Hutool, Lombok, Fastjson

### 前端
- **框架**: Vue 3 (Composition API)
- **构建工具**: Vite
- **状态管理**: Pinia / Vuex
- **UI 组件库**: Ant Design Vue
- **数据可视化**: ECharts
- **地图服务**: 高德地图 (Amap API)

## ✨ 核心功能

- **用户认证体系**: 
  - 邮箱与密码注册、登录，一次性邮件链接验证邮箱和重置密码；不使用短信验证。
  - 访问凭据只保存在用户端内存，刷新会话由安全 Cookie 传输。
  - 接口、兼容边界和已验证范围见[邮箱身份 HTTP 链路](docs/data/identity-http.md)。
- **内容发布系统**:
  - 旅游心得发布，支持多图上传、富文本内容、标签分类。
  - 自动提取图片地理信息或手动选择旅游地点。
- **社交互动**:
  - 帖子点赞、收藏功能。
  - 深度社交：用户关注系统、粉丝统计、关注趋势分析。
  - 多层级评论系统。
- **智能 AI 助手**:
  - **小智助手**: 支持流式 (SSE) 聊天，具备长期记忆功能。
  - **智能客服**: 基于大模型调用的客服系统，支持历史记录回溯。
- **后台管理与统计**:
  - 仪表盘数据可视化，实时监控用户增长与内容动态。
  - 完善的位置信息管理与内容审核工具。

## 本地启动

准备 JDK 17，以及 MySQL、Redis 和 MongoDB；容器版本与资源配置以 [Compose 配置](deploy/compose.yaml) 为准。Node.js 版本须同时满足 [web](web/package.json) 和 [admin](admin/package.json) 的 `engines`，CI 使用 Node.js 22。后端使用已提交的 [Maven Wrapper](business/mvnw)，前端使用 npm 锁文件。容器验收需要运行中的 Docker Engine 和 Docker Compose，只有 Compose CLI 不够。

### 后端

1. 新建空的本地 MySQL 数据库，导入 [基线](sql/travel_share.sql)，再按文件名顺序执行 [增量迁移](sql/migrations/)。基线含删表语句，不能用来升级已有库；已有数据库只应用所需迁移。迁移默认只检查并输出差异，显式设置脚本开头说明的 `@apply_*` 变量后才执行。旧账户升级遵循 [邮箱迁移手册](docs/data/identity-migration.md)。
2. 在 [资源目录](business/src/main/resources/) 中，将 `application.properties.example` 和 `application.yml.example` 分别复制为去掉 `.example` 后缀的本地文件（已被 Git 忽略），保留已有配置。按 [.env.example](.env.example) 在运行环境中注入所需变量；Spring 不会自动加载仓库根的 `.env` 文件。启动前核对连接的是自己的开发库，而非生产或共享测试库。凭据管理见 [安全说明](SECURITY.md)，不得输出或提交实际凭据。
3. 在 `business` 目录运行 `./mvnw spring-boot:run`（Windows 使用 `./mvnw.cmd spring-boot:run`）。

邮箱链接基础地址、生产 HTTPS 和本地 Cookie 配置遵循 [身份部署要求](docs/data/identity-http.md#部署要求)。前端地址必须与配置的可信来源一致，`localhost` 和 `127.0.0.1` 不可混用。管理员认证是独立边界，不能用会员凭据代替。

### 前端

在 [用户端](web/README.md) 或 [管理端](admin/README.md) 目录运行 `npm ci`，再运行 `npm run dev`。访问终端显示的开发地址。

### 本地地图配置

地图的后端服务密钥、浏览器 JS key 和浏览器安全码是三种不同配置：后端只读取 `AMAP_WEB_SERVICE_KEY`；生产前端容器在启动时从 `AMAP_JS_KEY` 生成公开运行时配置；`AMAP_JS_SECURITY_CODE` 只留在 Nginx 同源代理。请从 [.env.example](.env.example) 的 `change-me` 占位符开始，在被 Git 忽略的本机环境文件或部署平台 Secrets 中提供真实值，绝不把真实值写进 `web/index.html`、源码、构建物或提交记录。完整数据边界与降级行为见 [每日地图数据链路](docs/data/itinerary-map.md)。

## 本地验证

| 范围 | 命令 | 工作目录 |
| --- | --- | --- |
| 后端 | `mvn --batch-mode --no-transfer-progress test` | 仓库根目录 |
| 用户端 | `npm test` 和 `npm run build` | `web/` |
| 管理端 | `node --test` 和 `npm run build` | `admin/` |
| 迁移与脚本回归 | `python -m unittest discover -s tests -t . -v` | 仓库根目录 |
| 后端集成 | `python -m scripts.run_backend_integration --containers` | 仓库根目录 |
| 浏览器旅程 | 见 [演示数据与浏览器旅程](docs/runbooks/demo-data-and-e2e.md) | 仓库根目录 |

迁移测试会创建并精确清理带批次标识的隔离库，连接由 `LYW_MIGRATION_TEST_DSN` 指定，未设置时读取本地 Spring 配置；运行前确认连接的是本机测试库，不要提供生产凭据。后端集成的 `--containers` 模式自动管理隔离容器，不读取宿主 MySQL 或 Redis 配置；预置 MySQL 模式、前置条件和清理策略见 [身份测试说明](docs/data/identity-http.md#本地与-ci-验证)。完整门禁以 [CI](.github/workflows/ci.yml) 为准。

## 部署与设计资料

部署入口见 [Compose 配置](deploy/compose.yaml) 和 [部署脚本](scripts/deploy/)。准备部署前先阅读 [服务器部署设计](docs/superpowers/specs/2026-08-30-tencent-lighthouse-constrained-deployment-design.md)，其中包含实际拓扑、构建、Nginx 入口和回滚边界。

- [备份与恢复](docs/runbooks/backup-and-restore.md)：加密冷备、隔离恢复、数据校验与演练记录。
- [身份事件响应](docs/runbooks/identity-incident-response.md)：刷新会话撤销、密钥轮换和强制重新登录。
- [生产就绪检查](docs/runbooks/2026-12-12-production-readiness-check.md)：已验证范围与 #32 的剩余差距。

新旅行行程平台按 [Issue #12](https://github.com/liao01/001biyee/issues/12) 分阶段建设。当前 Compose 尚未包含 MinIO，OpenSearch 是默认不启动的可选 profile，不能据现有部署声称完整平台已上线。

[领域词汇](CONTEXT.md) 与 [架构决策](docs/adr/) 记录当前项目约定。[历史计划](docs/superpowers/plans/) 和 [设计稿](docs/superpowers/specs/) 供追溯背景，勾选状态不代表当前进度。任务与规格见 [Issue 管理约定](docs/agents/issue-tracker.md)。
