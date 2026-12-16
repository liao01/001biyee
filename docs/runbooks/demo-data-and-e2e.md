# 本地演示数据与浏览器端到端旅程

本文说明如何在本机隔离环境中生成稳定的演示数据，并用 Playwright 跑关键旅程。只用于本机或一次性环境；不得连接生产或共享数据库，不得在 `prod` profile 下启用邮件捕获。

## 组成

| 部分 | 位置 | 作用 |
| --- | --- | --- |
| 邮件捕获网关 | `business/.../identity/infrastructure/CapturingIdentityMailGateway.java` | 设置 `app.identity.mail-capture-dir` 后，把验证与重置链接写成本地 JSON 文件，替代真实发信；`prod` profile 拒绝启动 |
| 演示数据生成器 | `scripts/seed_demo_data.py` | 只通过正式 HTTP 接口注册、验证、建行程、邀请、记账、记录到访、发布；只接受回环地址 |
| 浏览器旅程 | `web/e2e/*.e2e.js`、`web/playwright.config.js` | 读取生成器结果文件，用浏览器验证关键旅程 |
| Dify 替身 | `scripts/e2e_dify_stub.py` | 只由 `scripts/run_browser_e2e.py` 在 `127.0.0.1` 随机端口启动，按 Dify Workflow 接口返回固定的规划建议和游记草稿，不调用任何模型 |

生成器不直接写数据库，验证邮箱也走正式的 `verify-email` 接口，只是令牌从捕获目录读取。

## 生成的数据

每次运行使用一个批次标签（默认是当前时间，只能是字母和数字），账户与行程都带这个标签，便于识别：

- 账户：`demo-<标签>-owner@example.test`（负责人）和 `demo-<标签>-companion@example.test`（同行者）。口令随机生成，只写入被 Git 忽略的 `.demo/demo-<标签>.json`，不打印到终端。
- 进行中的行程（杭州）：昨天到后天；同行者以可编辑身份加入；一笔共同的预计住宿费用；昨天的安排已记录实际到访和个人实际费用。
- 已完成的行程（苏州）：10 天前到 7 天前；全部安排已记录到访；已提交公开。
- 计划中的行程（成都）：30 天后开始。
- 负责人的旅行偏好。

日期相对运行当天计算，因此不同日期生成的数据内容不同，但结构和状态稳定。

两处依赖外部服务的环节不在生成器里完成：

- **公开审核**：本机没有配置内容安全服务时，公开请求进入人工审核（结果文件中 `pendingReview: true`），同行者复制公开行程一步会跳过。需要演示公开与复制时，在管理端审核队列中通过后再操作。
- **AI 游记生成与 AI 规划**：真实生成需要 Dify。`scripts/run_browser_e2e.py` 用本机 Dify 替身覆盖这两段旅程（见下文）；手动启动后端时没有替身，需要在配置 AI 后现场演示。

## 运行步骤

以下命令中的端口和口令只是本机一次性示例。

1. 启动一次性 MySQL 与 Redis，并用数据库基线初始化（基线已包含全部迁移）。容器加上可识别的标签，便于结束后清理：

   ```powershell
   docker run -d --name lyw-demo-mysql --label lyw.purpose=demo-seed-e2e -e MYSQL_ROOT_PASSWORD=demo-only-local -e MYSQL_DATABASE=travel_share -p 127.0.0.1:33308:3306 -v "${PWD}/sql/travel_share.sql:/docker-entrypoint-initdb.d/001.sql:ro" mysql:8.4.6 --character-set-server=utf8mb4
   ```

   ```powershell
   docker run -d --name lyw-demo-redis --label lyw.purpose=demo-seed-e2e -p 127.0.0.1:36380:6379 redis:7.4.5-alpine
   ```

2. 启动后端，指向一次性容器并开启邮件捕获（PowerShell）：

   ```powershell
   $env:SPRING_DATASOURCE_URL = 'jdbc:mysql://127.0.0.1:33308/travel_share?characterEncoding=UTF8&serverTimezone=Asia/Shanghai'
   $env:SPRING_DATASOURCE_USERNAME = 'root'
   $env:SPRING_DATASOURCE_PASSWORD = 'demo-only-local'
   $env:SPRING_DATA_REDIS_HOST = '127.0.0.1'
   $env:SPRING_DATA_REDIS_PORT = '36380'
   $env:SPRING_DATA_REDIS_PASSWORD = ''
   $env:APP_IDENTITY_MAIL_CAPTURE_DIR = "$PWD/.demo/mail"
   $env:IDENTITY_SECURE_COOKIE = 'false'
   $env:APP_PUBLIC_URL = 'http://localhost:5173'
   $env:SERVER_ADDRESS = '127.0.0.1'
   mvn -pl business -DskipTests spring-boot:run
   ```

   本机 HTTP 下刷新 Cookie 不能带 `Secure`，所以关闭 `identity.secure-cookie`；生产 profile 会强制开启。

3. 生成演示数据：

   ```powershell
   python -m scripts.seed_demo_data --mail-capture-dir .demo/mail
   ```

   成功后输出结果文件路径，例如 `.demo/demo-20261213151000.json`。

4. 运行浏览器旅程（在 `web/`）。`PLAYWRIGHT_CHANNEL=msedge` 或 `chrome` 复用本机已安装的浏览器；不设置时需要先执行 `npx playwright install chromium`。未设置 `E2E_BASE_URL` 时会自动启动 Vite 开发服务器：

   ```powershell
   $env:E2E_DEMO_FILE = '../.demo/demo-20261213151000.json'; $env:PLAYWRIGHT_CHANNEL = 'msedge'; npm run test:e2e
   ```

   设置 `E2E_RECORD_VIDEO=1` 会为每段旅程录制视频，可作为演示脚本的录像。失败时的截图和追踪文件在 `web/test-results/`，HTML 报告在 `web/playwright-report/`，两者都被 Git 忽略。

## 覆盖的旅程

| 旅程 | 验证内容 |
| --- | --- |
| 登录与行程列表 | 负责人登录后，在“我的行程”看到进行中、已完成和计划中的三段行程；刷新页面后会话保持 |
| 旅行执行、费用、协作 | 进行中的行程显示实际到访、共同住宿费用和协作成员 |
| 计划与实际、游记入口 | 已完成的行程显示计划路线与实际路线，游记面板可以选择实际到访（不触发 AI 生成） |
| 共享行程与协作权限 | 同行者在“共享给我的行程”分组中看到共享行程及其权限，可以打开；打不开负责人的其他行程 |
| 公开审核 | 待审核的公开行程不对匿名访客展示 |
| 邮箱认证 | 新用户在登录弹窗注册，从捕获的验证邮件打开链接完成验证，登录后刷新会话保持 |
| AI 规划（替身） | 负责人保存规划需求（至少选一项偏好）、生成建议、查看差异，确认前行程不变，确认后建议写入行程并在刷新后保留 |
| AI 游记（替身） | 已完成行程的负责人选择实际到访、填写可公开描述、生成草稿、确认发布；本机没有内容安全服务，进入人工审核 |
| 公开复制 | 管理员通过苏州行程的公开审核后，同行者把公开行程复制为自己的独立草稿 |
| 为你推荐 | 同行者保存目的地偏好后，在推荐结果中看到公开内容及推荐理由 |
| 举报与申诉 | 管理员通过专用的厦门行程后，同行者在公开页举报；管理员删除公开版本后匿名访客看不到内容、举报人收到结果；作者在“举报与申诉”中申诉；原处理人没有复核选项，由另一名管理员撤销删除后内容恢复展示，作者与举报人都收到复核结果 |

举报与申诉旅程需要管理员操作。管理端登录要求图片验证码，所以 `scripts/run_browser_e2e.py` 会在一次性数据库中登记两名无法登录的管理员（随机口令），用本次随机生成的 `JWT_SECRET` 签发令牌，只通过 `E2E_ADMIN_TOKEN`、`E2E_APPEAL_REVIEWER_TOKEN` 环境变量交给 Playwright，不写入文件。按上文手动运行 `npm run test:e2e` 时没有这两个变量，该旅程以及依赖审核通过的公开复制、推荐旅程会跳过。

AI 规划与 AI 游记旅程使用 `scripts/e2e_dify_stub.py`：运行器启动替身后，把 `DIFY_ITINERARY_*` 与 `DIFY_TRAVELOGUE_*` 指向它（只接受 `http://127.0.0.1:` 地址，密钥与用户哈希每次随机）。替身只校验 Bearer 密钥和输入形状，返回固定的“演示建议：夜间散步”和“演示游记：…”，不记录请求内容。它证明的是前后端与 Dify Workflow 契约的连通，不代表真实模型的输出质量。

## 在 CI 中运行

CI 的 `browser-e2e` 任务（Browser journeys (Playwright)）在每次推送和 PR 上运行这些旅程：

1. 启动一次性 MySQL 与 Redis 服务（只绑定 `127.0.0.1`），载入 `sql/travel_share.sql`；
2. 打包后端 jar，安装锁定版本的前端依赖和 Playwright Chromium；
3. 运行 `python3 -m scripts.run_browser_e2e`：它复制仓库中的 `application.properties.example` 作为唯一配置启动后端，类密钥取值每次随机生成，AI、地图、MongoDB 指向不可达的本机端口，发现、内容安全、预订参考与 AI 游记保持未配置；邮件写入本地捕获目录；然后生成演示数据并执行 `npm run test:e2e`，结束时停止后端。
4. 失败时上传 Playwright 报告、失败现场和后端日志（保留 7 天）；含演示账户口令的结果文件不上传。

整个任务不使用任何仓库 Secrets。本机复现同样的流程（数据库与 Redis 需为回环地址上的一次性实例）：

```powershell
$env:DB_USERNAME = 'root'; $env:DB_PASSWORD = 'change-me'; $env:PLAYWRIGHT_CHANNEL = 'msedge'; python -m scripts.run_browser_e2e --db-url 'jdbc:mysql://127.0.0.1:33308/travel_share?characterEncoding=UTF8&serverTimezone=Asia/Shanghai' --redis-port 36380
```

运行前先执行 `mvn -pl business -am -DskipTests package`。产物在 `.demo/e2e/`，结束后删除。运行器用固定编号登记两名管理员，**每次运行都需要一个刚载入基线的空库**；在同一个库上重跑会因主键冲突失败，需先重建一次性 MySQL。

## 运行时基线

`scripts/measure_runtime_baseline.py` 复用浏览器旅程的启动方式：只读取示例配置启动后端，生成一批演示数据，然后对关键接口逐个发送并发请求，并通过只在本次回环地址上暴露的 Prometheus 端点记录 JVM 内存、线程和连接池占用。默认每个接口预热 30 次、以并发 8 测量 300 次；发现页依赖可选的 OpenSearch，不在其中。

```powershell
$env:DB_USERNAME = 'root'; $env:DB_PASSWORD = 'change-me'; python -m scripts.measure_runtime_baseline --db-url 'jdbc:mysql://127.0.0.1:33310/travel_share?characterEncoding=UTF8&serverTimezone=Asia/Shanghai' --redis-port 36381
```

脚本在终端打印 Markdown 表格，并把完整结果写入 `.demo/baseline/`。要找出慢 SQL，测量前在一次性 MySQL 中执行 `TRUNCATE performance_schema.events_statements_summary_by_digest`，测量后按 `SUM_TIMER_WAIT` 排序查看该表。结果只代表当前机器上的一次性环境；最近一次结果记录在[产品化验收检查](2026-12-12-production-readiness-check.md#本机运行时基线2026-12-15)中。

## 清理

演示数据只存在于一次性容器中，删除容器即可清理；结束后按标签回查：

```powershell
docker rm -f lyw-demo-mysql lyw-demo-redis
```

```powershell
docker ps -a --filter label=lyw.purpose=demo-seed-e2e
```

`.demo/` 目录保存口令和捕获邮件，不再需要时删除。
