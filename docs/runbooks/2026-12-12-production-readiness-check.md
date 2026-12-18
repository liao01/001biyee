# 2026-12-12 产品化验收检查（#32 部分）

状态：**#32 的本地可验证部分已补齐（2026-12-15），尚未在正式环境验收**。2026-12-15 补充了 11 段浏览器旅程（含邮箱认证、AI 规划与 AI 游记替身、公开复制、推荐）、对象级授权复核、后端依赖审计、备份恢复与部署回滚演练和新的运行时基线，见下文“2026-12-15 补充”。本文不代表任何正式环境已部署或已通过验收。

## 范围与环境

- 分支：`codex/20260829-intelligent-travel-platform`，已在本地合入 #28（行为驱动的混合推荐）与 #31（AI 运营与异步任务看板）；未推送，未合入 `master`。
- #30 的工作在 2026-12-12 的检查时仍在独立 worktree 中且未提交；2026-12-13 已移入本分支，见下文差距 1。
- 本机 Windows，JDK 17、Node.js 24（CI 使用 22）。MySQL 测试使用一次性带标签容器 `mysql:8.4.6`，结束后已删除；未连接任何生产或共享数据库，未调用真实邮件、AI、地图或预订供应商。

## 门禁结果

| CI 步骤 | 本地结果 |
| --- | --- |
| 后端 `mvn test`（单元、契约、ArchUnit 边界） | 338 项通过 |
| 安全回归测试 | 37 项通过 |
| 工作区与全部可达 Git 对象秘密扫描 | 0 项发现 |
| 用户端 Vitest / 生产构建 / `npm audit` | 201 项通过 / 成功 / 0 漏洞 |
| 管理端单元测试 / 生产构建 / `npm audit` | 7 项通过 / 成功 / 0 漏洞 |
| Python 迁移与回归测试（隔离 MySQL） | 116 项中 115 项通过；Compose 契约测试失败，原因见下 |
| MySQL HTTP 与持久化集成测试 | 修复后，可执行的测试全部通过；依赖 Redis、OpenSearch 容器的测试未执行，原因见下 |

### 本次修复

- `PostDeleteAuthorizationIT` 在 #29 引入 `PostModerationService` 后无法装配测试上下文（与本次合并无关）。测试配置补充该协作者的替身后，2 项测试通过。
- 管理端已有 `node --test` 测试从未进入 CI。新增 `npm test` 脚本，并在 CI 管理端任务中于构建前执行。

### 2026-12-13 补充

- 新增本地邮件捕获网关、演示数据生成器和 Playwright 浏览器旅程，见[运行手册](demo-data-and-e2e.md)。在一次性 MySQL 与 Redis 上连续生成两批演示数据，5 段浏览器旅程两次全部通过；容器结束后已删除。
- 接入 CI 时发现并修复一个后端启动缺陷：示例配置中预订参考供应商地址的空默认值被 `@ConditionalOnProperty` 视为“已配置”，未设置该变量时后端无法启动。现在只有非空地址才启用供应商；邮件捕获目录为空时也会拒绝启动，而不是写入当前目录。
- 浏览器旅程发现并修复一个用户端缺陷：路由在身份恢复前就执行首个守卫，刷新或直接打开受保护页面（如某个行程）时，即使会话有效也会被送回发现页。现在先恢复身份再安装路由，并有单元测试防回归。

### 未在本机执行的项目

- Compose 契约测试：本机 `docker` 命令是 WSL 包装器，无法读取测试传入的 Windows 绝对路径。这是环境限制，CI 的 Linux runner 不受影响；需在 Linux 或 CI 中确认。
- `ItineraryMapHttpIT`、`RedisRouteReferenceCacheIT`、`RedisBookingReferenceSearchCacheIT`、`IdentityRedisIT`、`OpenSearchIndexIT`、`DiscoverySyncOpenSearchIT`：需要 Testcontainers 访问 Docker 引擎，而本机 Java 进程无法连接 WSL 内的守护进程。需在 CI 的 `migration-tests` 与 `discovery-integration` 任务中确认。

## 关键旅程的自动化证据

下表把 #32 要求的关键旅程映射到已有的 HTTP 级自动化测试。这些测试覆盖服务端契约，不等同于浏览器端到端测试。

| 旅程 | 主要证据 |
| --- | --- |
| 邮箱认证 | `IdentityHttpIT`（27 项）、`IdentitySocketIT`：注册、验证、登录、刷新轮换、登出撤销、一次性重置 |
| AI 规划 | `ItineraryPlanningHttpIT`：生成、确认、拒绝，AI 不直接写正式行程；`RevisionProposalValidatorTests` |
| 协作预算 | `ItineraryCollaborationHttpIT`、`ItineraryExpenseHttpIT`：角色权限、个人费用私有、共同费用分摊 |
| 旅行执行 | `ItineraryExecutionHttpIT`：仅进行中可记录、计划与实际对比 |
| 公开复制 | `ItineraryHttpIT`：仅负责人公开、公开快照排除私有数据、撤回不影响副本 |
| 游记 | `TravelogueHttpIT`：仅已完成行程、确认后发布一次 |
| 推荐 | `PreferenceHttpIT`、`RecommendationHttpIT`、`OfflineRecommendationEvaluationTests` |
| 治理 | `PostModerationHttpIT`、`CommentModerationMySqlIT`、`ModerationStoreIT`；`GovernanceHttpIT`、`GovernanceReportLimitTests`，浏览器旅程“举报与申诉” |
| 运营 | `OperationsDashboardIT`、`OperationsTaskIT` |

## 安全检查

- 对象级权限：越权读写均由后端拒绝并有测试覆盖，例如 `activeReaderCannotManageMembersAndTheRequestDoesNotWriteCollaborationFacts`、`sharedExpenseCanBeReadButNotWrittenByReaderAndPersonalExpenseStaysPrivate`、`readerCanReadButCannotEditTheItinerary`，以及评论所有权测试。
- 令牌：刷新单次轮换、登出撤销、重置后撤销全部会话、到期即拒绝，由 `IdentityHttpIT` 覆盖。
- 隐私过滤：公开快照、游记投影、发现与推荐只读取公开字段，分别由 `onlyOwnerPublishesTheReviewedPlanWithoutPrivateDataAndCanWithdrawIt`、游记与推荐测试覆盖。
- 依赖与秘密：两端 `npm audit` 0 漏洞；工作区与全部历史扫描 0 项发现。后端 Maven 依赖尚无自动化漏洞审计，列为待办。
- 结论：本次检查未发现已知高危安全阻塞，但这不能替代 #30 落地后的完整复查。

### 2026-12-15 补充（#32 验收）

| 验收项 | 证据 |
| --- | --- |
| 关键旅程端到端 | 11 段浏览器旅程本机全部通过（`web/e2e/journeys.e2e.js`、`governance.e2e.js`、`platform.e2e.js`），覆盖邮箱认证、AI 规划、协作预算、旅行执行、公开复制、游记、推荐和举报申诉；AI 两段使用回环地址上的 Dify 替身，见[运行手册](demo-data-and-e2e.md#覆盖的旅程) |
| 对象级权限、令牌、隐私过滤 | [对象级授权复核](../security/2026-12-15-object-authorization-review.md)：修复小智聊天记忆跨会员读取，规划接口对他人行程统一返回 404；新增越权 HTTP 集成测试 |
| 依赖与秘密检查 | [后端依赖审计](../security/2026-12-15-dependency-audit.md)：Spring Boot 3.5.16 等升级后 OSV-Scanner 无未处理漏洞（5 项有理由的例外，2027-06-30 复查），审计步骤进入 CI；工作区与全部可达 Git 对象秘密扫描 0 项 |
| 备份恢复与部署回滚 | [2026-12-15 演练记录](2026-12-15-backup-restore-rollback-drill.md)：两个恢复点、隔离恢复逐表一致、会话失效、实测 RPO/RTO；hotfix6 → candidate → hotfix6 → candidate 回滚，发现并修复 Windows 构建的 CRLF 问题，记录了阻断无损回滚的凭据升级问题 |
| 演示数据、架构、运行指标、演示脚本 | [演示数据](demo-data-and-e2e.md)、[架构说明](../architecture.md)、下文 2026-12-15 运行时基线、[演示脚本](demo-script.md) |

门禁（2026-12-15，本机）：后端 `mvn test` 372 + 1 项通过；用户端 Vitest 221 项（54 个文件）通过、生产构建成功；管理端 `node --test` 10 项通过、生产构建成功；Python 测试 154 项中 151 项在 Windows 通过，其余 3 项 Compose 契约测试因 Windows 路径传给 WSL Docker 而失败，在 WSL 中以 Linux 方式运行 8 项全部通过；`ItineraryPlanningHttpIT` 在一次性 MySQL 上 4 项通过。

升级回归（本次发现并修复）：hutool 5.8.48 把 JWT 数字声明包装为 `NumberWithFormat`，原校验只接受 `Integer`/`Long`，所有会员访问凭据都被拒绝（浏览器旅程在 `/web/identity/me` 返回 401 时暴露）；已修复并新增 `JwtAccessTokenServiceTests`。AI 规划表单允许不选偏好就保存，后端 400 被显示为“网络错误”；已改为本地提示并为 `INVALID_REQUEST` 提供明确文案。

## 本机运行时基线（2026-12-15）

与 2026-12-13 相同的脚本、参数和机器，后端为本分支（Spring Boot 3.5.16 及依赖升级之后）。**同样只代表这台开发机上的一次性环境。**

| 接口 | 请求数 | 错误率 | 吞吐 (次/秒) | p50 (ms) | p95 (ms) | p99 (ms) | 最大 (ms) |
|---|---:|---:|---:|---:|---:|---:|---:|
| `GET /web/identity/me` | 300 | 0% | 545.8 | 13.5 | 24.1 | 28.7 | 39.9 |
| `GET /web/itineraries` | 300 | 0% | 316.1 | 23.3 | 37.1 | 44.8 | 62.6 |
| `GET /web/itineraries/shared` | 300 | 0% | 329.6 | 21.9 | 37.4 | 45.1 | 66.1 |
| `GET /web/itineraries/{id}` | 300 | 0% | 302.6 | 25.2 | 32.9 | 43.3 | 49.9 |
| `GET /web/itineraries/{id}/members` | 300 | 0% | 292.1 | 26.4 | 32.3 | 41.2 | 47.6 |
| `GET …/execution-overview` | 300 | 0% | 165.1 | 45.1 | 74.6 | 87.7 | 95.1 |
| `GET …/execution-comparison` | 300 | 0% | 260.5 | 29.2 | 45.6 | 54.1 | 61.7 |
| `GET …/expenses` | 300 | 0% | 255.8 | 30.4 | 36.0 | 56.2 | 61.2 |
| `GET /web/recommendations` | 300 | 0% | 172.5 | 46.1 | 51.5 | 60.8 | 65.7 |
| `POST …/execution-records`（写） | 300 | 0% | 88.2 | 89.4 | 111.6 | 119.0 | 124.3 |

资源占用（Prometheus，测量前 → 测量后）：堆内存 70 MB → 116 MB，非堆 148 MB → 167 MB，存活线程 31 → 31，结束时活动数据库连接 0、无等待连接。与 2026-12-13 相比：多数读接口吞吐低 2%–16%（`execution-comparison` 高 10%）；`identity/me`、两个行程列表的 p95 高 35%–67%，其余读接口 p95 持平或更低；写接口和推荐接口更快。两次都只测一轮，没有同机多轮波动数据，这些差异不作为性能回归或改进的结论。

部署形态的资源占用（演练栈，`deploy/compose.yaml` 的内存上限，空闲时 `docker stats` 单次采样）：后端 333 MiB / 512 MiB，MySQL 196 / 384 MiB，Mongo 221 / 384 MiB，Redis 5 / 96 MiB，前端 14 / 64 MiB，Prometheus 22 / 128 MiB；全部容器重启 0 次、无 OOM。

## 本机运行时基线（2026-12-13）

用 `python -m scripts.measure_runtime_baseline` 测量，步骤见[运行手册](demo-data-and-e2e.md#运行时基线)。环境：Windows 11、16 个逻辑处理器的 AMD 处理器、JDK 17、默认 JVM 参数；MySQL 8.4.6 与 Redis 7.4.5 运行在 WSL Docker 中；后端只读取示例配置，连接池上限 10。数据为一批演示数据（3 段行程）。每个接口先预热 30 次，再以并发 8 发送 300 次请求，延迟为客户端测得的完整往返时间。

**这些数字只代表这台开发机上的一次性环境，不是容量承诺，也不能直接换算成线上表现。**

| 接口 | 请求数 | 错误率 | 吞吐 (次/秒) | p50 (ms) | p95 (ms) | p99 (ms) | 最大 (ms) |
|---|---:|---:|---:|---:|---:|---:|---:|
| `GET /web/identity/me` | 300 | 0% | 639.8 | 12.2 | 14.4 | 16.5 | 24.7 |
| `GET /web/itineraries` | 300 | 0% | 378.0 | 20.0 | 25.7 | 38.1 | 44.2 |
| `GET /web/itineraries/shared` | 300 | 0% | 369.8 | 20.5 | 27.7 | 36.7 | 37.9 |
| `GET /web/itineraries/{id}` | 300 | 0% | 309.7 | 24.7 | 36.1 | 45.2 | 49.6 |
| `GET /web/itineraries/{id}/members` | 300 | 0% | 318.4 | 23.5 | 37.1 | 44.4 | 49.1 |
| `GET …/execution-overview` | 300 | 0% | 168.8 | 41.0 | 74.3 | 101.9 | 134.2 |
| `GET …/execution-comparison` | 300 | 0% | 236.4 | 31.6 | 45.6 | 54.4 | 64.4 |
| `GET …/expenses` | 300 | 0% | 280.6 | 27.8 | 36.1 | 48.1 | 51.9 |
| `GET /web/recommendations` | 300 | 0% | 141.6 | 51.4 | 85.5 | 109.2 | 126.1 |
| `POST …/execution-records`（写） | 300 | 0% | 65.1 | 120.3 | 148.7 | 156.0 | 174.6 |

资源占用（Prometheus，测量前 → 测量后）：堆内存 63 MB → 55 MB，非堆 145 MB → 163 MB，存活线程 31 → 31，测量结束时活动数据库连接 0、无等待连接。

慢 SQL（`performance_schema` 语句摘要，测量前清零）：

- 写接口的耗时几乎全部来自行锁等待：`SELECT … FROM itinerary WHERE id = ? FOR UPDATE` 共 27.6 秒，其中 27.5 秒是锁等待。基线让 8 个并发请求写同一段行程，而同一行程的写入按设计串行，这是最坏情况，不是缺陷；不同行程之间的写入不会互相等待。
- 推荐接口中按复制记录统计目的地的查询被标记为未使用索引。`EXPLAIN` 显示这是因为演示环境中 `itinerary_copy_source` 为空，优化器选择全表扫描空表。
  - 已在接近生产规模的数据上复核（2026-12-13）：在一次性 MySQL 8.4.6 中直接写入 50.3 万条行程命令（2 万名成员，分布在最近 365 天）、2.6 万条复制记录和 2000 个公开版本，执行 `ANALYZE TABLE` 后对代码实际使用的 120 天窗口做 `EXPLAIN ANALYZE`。
  - 三种成员的执行计划都先按 `idx_itinerary_command_member_created` 对该成员做范围扫描，其余三张表都是单行索引查找，没有全表扫描。
  - 实测：普通成员（窗口内 9 次复制）3.2 ms；高频成员（窗口内 479 次复制，返回 100 个目的地）8.0 ms；没有复制记录的成员 0.5 ms。结论：不需要修改。
- 其余查询平均都在 1 ms 以内，均使用索引。

未覆盖：发现页依赖可选的 OpenSearch，不在本基线内（其集成测试在 CI 的 Discovery OpenSearch 任务中）；AI 规划、AI 游记、地图和公开审核依赖外部服务，未测量；没有测量多段行程、大数据量或长时间运行下的表现。

## 产品化差距（#32 剩余工作）

1. **#30 举报与申诉**：已合入（2026-12-13）。Codex 未提交的实现已移到本分支，补充了每名会员 24 小时 20 次的举报上限，迁移改为 `20261213_content_governance.sql`；举报、处置、通知、申诉和独立复核已有 HTTP 集成测试与浏览器旅程。
2. **部署拓扑**：
   - OpenSearch 已作为可选 `search` profile 加入 Compose，默认不启动；2GB 共存主机保持发现搜索关闭。生产启用前还需扩容或使用外部实例，并配置认证与加密，见[发现与搜索数据链路](../data/discovery-search.md#单机部署)。
   - MinIO 未加入：后端没有对象存储适配器，上传仍写入本地目录。只加容器不会被使用；需要先实现兼容 S3 的存储适配器和既有文件迁移，再补部署与备份。
3. **备份恢复与部署回滚演练**：已在本机隔离环境完成（2026-12-15），见[演练记录](2026-12-15-backup-restore-rollback-drill.md)。仍缺备份调度、异地副本和生产环境演练；新版本登录会让回滚后的旧版本无法登录该会员，需产品决定。
4. **稳定演示数据**：已完成（本地生成器），并有[演示脚本](demo-script.md)。AI 规划与 AI 游记在自动化旅程中用 Dify 替身，真实生成仍需配置 Dify。
5. **浏览器端到端旅程**：已覆盖 11 段关键旅程（2026-12-15），在 CI 的 `browser-e2e` 任务中运行，不使用任何 Secrets。
6. **后端依赖漏洞审计**：已完成（2026-12-15），见[依赖审计](../security/2026-12-15-dependency-audit.md)；CI 新增 OSV-Scanner 步骤。
7. **运行指标证据**：已有本机运行时基线（2026-12-13、2026-12-15）和部署形态的资源采样；尚无在正式运行环境中采集的指标记录。
8. **协作者的行程列表**：已完成（2026-12-13）。“我的行程”页新增“共享给我的行程”分组，标出可编辑或只读；共享编号经行程模块的访问端口由协作模块提供，行程模块不读取协作表。

## 清理

一次性 MySQL 容器按名称和批次标签核对后已删除，回查无残留。Maven、npm 构建产物位于各自被 Git 忽略的目录中。
