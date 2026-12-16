# 架构概览

本文是面向评审者的导航页，概括旅游分享与智能旅行平台当前的模块、事实源和部署形态。正式规则仍以 [领域词汇](../CONTEXT.md)、[ADR](adr/)、数据库基线与迁移、控制器及各模块数据文档为准；本文不复制字段、枚举或配置值，出现冲突时以这些事实源为准。

## 产品主线

旅行行程是核心业务对象。一次旅行沿以下链路推进，每一步都有独立的正式事实，后一步只通过前一步的应用接口读取：

1. 邮箱身份：注册、验证、登录、刷新与密码重置。
2. 行程规划：手工创建行程，或提交行程规划需求并确认 AI 行程修订建议。
3. 地图与预订参考：确认地点、查看按日路线参考，检索并选入酒店、火车或航班参考。
4. 协作与费用：负责人邀请可编辑或只读成员；成员记录预计与实际、个人与共同费用并计算分摊。
5. 旅行执行：进行中的行程记录实际到访、体验和实际费用，完成后比较计划与实际。
6. 社区：负责人公开行程，其他用户复制为独立行程；已完成行程生成并发布游记。
7. 发现与推荐：统一发现页搜索目的地、公开行程和游记；推荐融合明确偏好、内容信号与当前用户自身行为。
8. 治理与运营：公开内容进入风险分流与人工审核；运营看板汇总 AI 调用与异步任务。

## 后端模块

后端是单一 Spring Boot 部署单元，按领域划分包边界（见 [ADR 0002](adr/0002-modular-monolith-first.md)）。跨模块协作只经过 `application` 包中的正式接口或提交后领域事件；`business/src/test/java/com/jiawa/lyw/architecture/` 中的 ArchUnit 测试阻止依赖其他模块的内部 Mapper 和实现类。

| 包 | 职责 | 数据文档 |
| --- | --- | --- |
| `identity` | 邮箱身份、BCrypt 与旧凭据兼容升级、一次性令牌、刷新会话 | [identity-http](data/identity-http.md)、[identity-migration](data/identity-migration.md) |
| `itinerary` | 行程聚合、生命周期、安排项、地点引用、公开快照与复制 | [itinerary](data/itinerary.md)、[itinerary-publication](data/itinerary-publication.md) |
| `itineraryplanning` | 结构化规划需求、版本化 AI 建议、规则校验、差异与确认 | [itinerary-planning](data/itinerary-planning.md) |
| `itinerarymap` | 地点检索与按日路线参考，外部失败可降级 | [itinerary-map](data/itinerary-map.md) |
| `bookingreference` | 酒店、火车、航班参考检索、缓存降级、手工录入与选入 | [itinerary-booking-reference](data/itinerary-booking-reference.md) |
| `itinerarycollaboration` | 成员邀请、角色、移除、负责人转让、变更记录与通知 | [itinerary-collaboration](data/itinerary-collaboration.md) |
| `itineraryexpense` | 不可覆盖的费用与更正链、可见范围、共同费用分摊 | [itinerary-expenses](data/itinerary-expenses.md) |
| `itineraryexecution` | 执行记录、计划与实际对比 | [itinerary-execution](data/itinerary-execution.md) |
| `travelogue` | 由完成行程生成游记草稿、编辑与发布为帖子 | [itinerary-travelogue](data/itinerary-travelogue.md) |
| `discovery` | 统一发现与搜索，索引可从 MySQL 重建 | [discovery-search](data/discovery-search.md) |
| `recommendation` | 明确偏好、冷启动排序与行为混合排序、隐私安全理由 | [recommendation](data/recommendation.md) |
| `moderation` | 统一风险结果、人工复核队列与处置决定 | [content-moderation](data/content-moderation.md) |
| `operations` | AI 调用指标、异步任务状态、受限重试与终止 | [operations](data/operations.md) |
| `controller`、`service` 等 | 既有社区帖子、评论、互动和后台统计；帖子详情遵循 [ADR 0001](adr/0001-post-detail-module-seam.md) | — |

## 事实源与派生数据

- MySQL 是全部正式业务数据的唯一事实源。结构由 [`sql/travel_share.sql`](../sql/travel_share.sql) 与按时间顺序应用的 [`sql/migrations/`](../sql/migrations/) 共同确定；每份迁移默认只报告差异，显式设置会话变量后才修改结构，并配有 `tests/scripts/` 中的重复执行与漂移回归测试。
- Redis 只保存可失效数据（路由与参考缓存、统计等）；OpenSearch 索引从 MySQL 公开事实重建；MongoDB 只保存 AI 对话原文。
- AI（Dify）、地图（高德）、邮件、内容安全和预订参考均位于适配器之后。供应商响应不进入正式领域模型，失败时降级或允许手工录入，不污染正式行程。
- 公开投影（公开行程、游记、发现、推荐）不包含成员身份、私人备注、个人费用和精确实时位置。

## 前端

- `web/`：Vue 3 用户端，按领域位于 `src/modules/`；HTTP 基址由 `src/utils/baseUrl.js` 统一管理，测试使用 Vitest 与 Vue Test Utils。
- `admin/`：Vue 3 与 Ant Design Vue 管理端，包含审核、运营看板和既有统计页面；纯逻辑使用 `node --test`。

## 部署

首个正式环境为单台云服务器，通过 Nginx 与 Docker Compose 运行，拓扑以 [`deploy/compose.yaml`](../deploy/compose.yaml) 和[部署设计](superpowers/specs/2026-08-30-tencent-lighthouse-constrained-deployment-design.md)为准。备份恢复见[运行手册](runbooks/backup-and-restore.md)。当前 Compose 与目标拓扑之间的差距记录在[产品化验收检查](runbooks/2026-12-12-production-readiness-check.md)中。

## 质量门禁

CI 定义见 [`.github/workflows/ci.yml`](../.github/workflows/ci.yml)：后端单元与架构测试、安全回归与全历史秘密扫描、后端依赖漏洞审计（OSV-Scanner，例外清单见 `osv-scanner.toml`）、用户端测试构建与依赖审计、管理端构建与审计、隔离 MySQL 迁移与 HTTP 集成测试、OpenSearch 集成测试、Compose 契约测试，以及浏览器端到端旅程。

浏览器端到端旅程（Playwright）在 CI 的 `browser-e2e` 任务和本机一次性环境中运行，不使用任何 Secrets；AI 规划与 AI 游记旅程由只监听回环地址的 Dify 替身提供固定响应。步骤见[本地演示数据与浏览器端到端旅程](runbooks/demo-data-and-e2e.md)，现场演示见[作品集演示脚本](runbooks/demo-script.md)，备份恢复与回滚演练见[2026-12-15 演练记录](runbooks/2026-12-15-backup-restore-rollback-drill.md)。
