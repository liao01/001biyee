# AGENTS.md

本项目采用前后端分离的模块化单体。目录与启动步骤见 [README](README.md)。代码生成器目录沿用仓库拼写 `gengerator/`。

## 事实源

- 领域词汇以根目录 `CONTEXT.md` 为准
- 架构决策以 `docs/adr/` 中状态有效的 ADR 为准
- MySQL 是正式业务数据的事实源；缓存和搜索数据应可重建
- 数据库当前结构由 `sql/travel_share.sql` 与按时间顺序应用的 `sql/migrations/` 共同确定
- 后端 API 路由与请求、响应结构以 `business/src/main/java/com/jiawa/lyw/controller/`、`req/` 和 `resp/` 为准；前端调用必须与其保持一致
- 运行时环境变量名称以 `.env.example` 为准；Spring 本地配置示例位于 `business/src/main/resources/*.example`

不要在页面组件、脚本或文档示例中复制业务枚举、领域状态或配置值。新增规则前先定位正式事实源及其调用链。

## 按需阅读

- 分析或修改领域行为前，阅读 `docs/agents/domain.md`、`CONTEXT.md` 以及与范围相关的 ADR
- 修改帖子详情入口、数据装配或互动流程时，阅读 `docs/adr/0001-post-detail-module-seam.md`
- 修改模块边界、跨模块依赖或服务拆分方案时，阅读 `docs/adr/0002-modular-monolith-first.md`
- 处理 Issue、任务规格或标签时，分别阅读 `docs/agents/issue-tracker.md` 和 `docs/agents/triage-labels.md`
- 修改凭据处理、安全扫描或 Git 历史净化流程时，阅读 `SECURITY.md`
- 修改部署配置或执行部署准备时，阅读 `docs/superpowers/specs/2026-08-30-tencent-lighthouse-constrained-deployment-design.md` 及对应部署文件

`docs/superpowers/plans/` 和其他带日期的设计文档记录历史方案，不自动覆盖当前代码、配置、迁移或 ADR。普通文案和局部样式修改不需要读取上述全部文档。

## 实现约定

- 后端模块协作与帖子详情入口遵循上述 ADR。架构测试只覆盖已划定的部分边界
- Vue 代码优先沿用 Composition API 和现有模块组织方式；共享 HTTP 基址继续通过各前端的 `src/utils/baseUrl.js` 管理
- 优先修改现有模块；只有真实复用或边界需要时才增加抽象
- 修改字段、接口、迁移或跨系统数据链路时，同步更新相应事实源、调用方和防回流测试
- 保留用户已有且与当前任务无关的改动

## 测试与验证

启动与本地验证见 [README](README.md)。完整门禁以 [CI](.github/workflows/ci.yml) 为准，不自行省略步骤。

- 根据修改范围先运行最小相关测试（后端可用 `mvn -pl business -Dtest=<TestClass> test`），再运行受影响模块的完整测试或构建
- 修改后端共享接口、领域逻辑、Mapper 或配置时，运行相应后端测试；跨模块改动运行根目录 Maven 测试
- 修改 `web/` 时运行相关 Vitest；影响构建、路由、共享组件或依赖时同时运行 `npm run build`
- 修改 `admin/` 时至少运行 `npm run build`
- 修改 SQL 基线或迁移时运行 `tests/scripts/` 中对应的迁移回归测试，并检查迁移可重复执行与旧规则残留
- 修改部署或安全相关文件时运行对应 Python 契约测试和仓库扫描
- 修复当前改动造成的失败并重新验证；无关的已有失败不扩大任务范围，但必须报告

本地测试使用一次性、可识别、可清理的测试数据，且不得连接生产环境；满足这些条件时可以直接运行，无需逐次询问。测试结束前清理临时数据并回查。

## 安全边界

- 密钥、令牌和真实凭据只进入被 Git 忽略的本地配置或部署平台 Secrets；仓库中的示例文件只能使用占位值
- `VITE_` 变量会进入浏览器产物，只能承载可公开配置
- 未经明确授权，不执行部署、推送、合并、生产数据迁移或外部系统写入
- 删除、覆盖或迁移难以恢复的数据前，核对准确目标和授权范围
- 可以自行运行只读检查、本地构建和不会访问生产环境的测试
- 提交或交付前按修改风险运行 `SECURITY.md` 中适用的扫描；报告只包含类别、路径和数量，不回显秘密原文

## 任务与规格

- 任务与规格使用 GitHub Issues 管理，具体操作见 `docs/agents/issue-tracker.md`
- 使用 `docs/agents/triage-labels.md` 定义的五类标签，不创建同义标签体系
- `#<number>` 可能是 Issue 或 PR；按项目文档规定先辨别类型

## 交付

核对需求、实际差异和无关改动，清理临时文件与测试数据，无法清理时按项目规则登记。报告实际改动、验证结果、未解决问题及未执行的外部操作。
