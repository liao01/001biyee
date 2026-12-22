# 旅行行程核心数据链路

本文记录手工旅行行程及正式地点引用的数据口径。MySQL 中的六张规范化表是行程当前状态、命令结果与条目地点的唯一事实源；Controller 响应、Vue 状态、缓存、日志以及任何 JSON 投影都不是独立事实源，必须能够从这些表和正式领域规则重新构建。

## 正式事实源

- 行程核心五表的结构、约束与收敛检查以 [`20260901_itinerary_core.sql`](../../sql/migrations/20260901_itinerary_core.sql) 为正式升级脚本；正式地点引用表以 [`20260905_itinerary_daily_map.sql`](../../sql/migrations/20260905_itinerary_daily_map.sql) 为正式升级脚本。已确认预订参考表以 [`20260912_itinerary_booking_reference.sql`](../../sql/migrations/20260912_itinerary_booking_reference.sql) 为正式升级脚本；成员协作扩展以 [`20260912_itinerary_collaboration.sql`](../../sql/migrations/20260912_itinerary_collaboration.sql) 为正式升级脚本。全新环境初始化由 [`travel_share.sql`](../../sql/travel_share.sql) 提供相同表契约。
- 领域不变量和状态行为以 [`ItineraryRules.java`](../../business/src/main/java/com/jiawa/lyw/itinerary/domain/ItineraryRules.java) 为准，本文不复制完整状态枚举或迁移矩阵。
- 写入事务、幂等和版本判断以 [`DefaultItineraryApplicationService.java`](../../business/src/main/java/com/jiawa/lyw/itinerary/application/DefaultItineraryApplicationService.java) 为准；模块外不得直接调用内部 Mapper。
- 持久化端口由 [`ItineraryRepository.java`](../../business/src/main/java/com/jiawa/lyw/itinerary/application/ItineraryRepository.java) 定义，MyBatis 映射只负责参数绑定和数据装配。
- HTTP 边界以 [`ItineraryController.java`](../../business/src/main/java/com/jiawa/lyw/itinerary/api/ItineraryController.java) 为准；可执行行为契约以 [`ItineraryHttpIT.java`](../../business/src/test/java/com/jiawa/lyw/itinerary/api/ItineraryHttpIT.java) 为准。
- 正式地点引用和可失效路线参考的唯一扩展口径见[每日地图数据链路](itinerary-map.md)；本页不重复维护该模块的字段、缓存或供应商边界。
- 已确认预订参考的唯一扩展口径见[预订参考数据链路](itinerary-booking-reference.md)；本页不复制其字段、缓存、候选令牌或供应商规则。
- 成员协作关系、邀请、站内通知与转让审计的唯一扩展口径见[行程成员协作数据链路](itinerary-collaboration.md)；负责人仍只以本页 `itinerary.owner_member_id` 为事实源，本页不复制协作表字段或权限状态。
- 分类预算、行程费用、更正及共同费用分摊见[行程费用数据链路](itinerary-expenses.md)。
- 公开状态、可分享页面和独立复制的事实源见[公开行程数据链路](itinerary-publication.md)。公开快照使用独立表。

## 六张正式 MySQL 事实源表

| 表 | 业务事实 | 主要字段口径 |
| --- | --- | --- |
| `itinerary` | 旅行行程聚合根 | 负责人、标题、起止日期、IANA 时区、ISO 4217 基准币种、状态、行程版本及创建/更新时间。负责人引用正式会员；版本从 1 开始并在每次成功命令后递增。 |
| `itinerary_destination` | 有序行程目的地 | 所属行程、名称、可选国家代码、时区、位置及审计时间。按位置和 ID 稳定排序，首项是主要目的地。 |
| `itinerary_day` | 日期范围内的日程日 | 所属行程、自然日期及审计时间。同一行程同一日期唯一；创建行程及日期扩展时由应用服务生成。 |
| `itinerary_item` | 日程日中的有序行程条目 | 同时保存所属行程与日程日、标题、可选地点、成对出现的起止时间、备注、可选预计费用、位置、软删除时间及审计时间。读取只返回未软删除条目。 |
| `itinerary_command` | 行程命令的幂等保留与结果 | 命令 UUID、执行成员、操作、目标行程、期望版本、规范化请求摘要、结果行程/条目/版本和创建时间。只保存摘要与最小结果，不保存原始 JSON 命令载荷。 |
| `itinerary_item_place` | 行程条目的正式地点引用 | 保存来源与来源地点 ID、供应商无关的名称/地址/行政区代码、GCJ02 经纬度和确认时间；不保存供应商原始 JSON 或路线响应。条目与行程分别由外键约束，应用层还必须验证二者属于同一聚合。 |
| `itinerary_booking_reference` | 已确认预订参考快照 | 独立事实，关联行程日和由确认创建的普通条目；字段、缓存和供应商边界以[预订参考数据链路](itinerary-booking-reference.md)为准。 |

外键保证目的地、日程日、条目和正式地点引用属于行程，条目还必须引用一个日程日。写入前，应用服务会从已锁定的聚合快照验证日程日、条目、目的地和地点引用 ID 的所属关系；`itinerary_item_place` 的两个独立外键不能替代 `item_id` 与 `itinerary_id` 的同一聚合校验。

## 写入、读取与事务边界

浏览器通过 `itineraryHttp.js` 调用正式 HTTP 接口；访问令牌仍由统一身份会话在内存中管理，不建立行程专用凭据存储。Controller 只转换 HTTP 模型并取得当前会员，所有业务写入都进入应用服务。

每个命令在一个 `READ_COMMITTED` 事务内完成：

1. 锁定聚合根并验证当前成员具备编辑权限；创建命令在写聚合前先保留命令 UUID。
2. 以命令 UUID、成员、操作和请求摘要判断首次执行、合法重放或幂等冲突。
3. 比较期望行程版本，验证日期、时间冲突、排序排列和状态迁移等领域规则。
4. 写入聚合数据并以旧版本为条件递增行程版本。
5. 在同一事务内补全命令结果；任何步骤失败都会回滚命令保留和业务写入。

同一命令 UUID 与相同内容重复送达时返回既有结果，不再次修改数据；同一 UUID 被不同成员、操作或内容复用时拒绝。版本冲突要求调用方重新读取完整快照，不能自动覆盖较新的修改。自己的行程列表（`GET /web/itineraries`）只返回当前会员负责的行程；共享行程列表（`GET /web/itineraries/shared`）只返回以已接受成员身份共享给当前会员的行程，附带其访问级别，并排除其负责的行程，两者使用相同的状态筛选和游标分页。详情只读取当前会员有权访问的行程；不存在与无权访问在 HTTP 边界均表现为未找到，避免泄露他人资源。

目的地替换是聚合内的事务性全量替换；行程条目删除使用 `deleted_at` 软删除。缩短日期范围时只允许删除范围外且没有条目的日程日；有条目的日期不会被隐式删除。`created_at` 表示首次持久化时间，`updated_at` 表示最近一次成功业务写入时间，均由应用提供的统一时钟写入或数据库默认值保护。

## 迁移、恢复与回滚

两个升级脚本均默认 dry-run。核心脚本只有在调用方显式设置 `@apply_itinerary_core_migration = 1` 时创建缺失表；正式地点脚本只有在显式设置 `@apply_itinerary_daily_map_migration = 1` 时收敛空表的缺失结构。地点脚本通过 MySQL 元数据核验字段完整定义、索引列顺序、外键目标及动作和 CHECK 表达式；同名错误对象会给出精确差异并中止。若既有地点表已有业务行，任何缺失或错误结构都在业务表 DDL 前中止，不自动臆造地点数据。迁移测试在随机前缀的隔离 MySQL schema 中验证 dry-run、重复执行、空表部分恢复、定义漂移拒绝、非空表无副作用失败以及全新初始化契约，并在结束时精确删除该 schema。

这些迁移不生成、迁移或删除历史业务数据。上线前必须完成数据库备份并保存迁移前 schema 证据；失败时先停止行程写流量并重新执行 dry-run 判断差异。若尚未产生行程数据，可以按外键逆序先删除 `itinerary_item_place`，再删除行程核心五表并恢复应用版本；若已经产生数据，不允许用删表作为回滚，应恢复备份到隔离库、核对行程、地点引用和命令数量，再以经过评审的前向迁移修复。任何共享或生产数据库操作都需要独立授权，本文不代表已经部署。

## 扩展边界

#18–#32 的修订建议、协作成员、预算与费用、预订参考、派生路线缓存、执行记录、公开复制、推荐和治理数据不得塞入这六张表的通用 JSON 字段。`itinerary_item_place` 只扩展行程条目的正式地点事实，不承载供应商响应、路线方案或缓存；地图搜索与路线计算通过正式应用接口消费它。其他扩展模块通过正式应用接口或领域事件引用行程 ID；只有属于手工行程且需要与版本命令原子一致的事实，才应在后续评审后扩展该聚合。

#18 的规划请求、修订建议、建议操作和建议确认由独立的[结构化行程规划数据链路](itinerary-planning.md)保存。规划模块只能通过正式应用接口读取当前快照和提交原子修订命令；Dify、规划仓储和前端均不得直接写本页定义的六张事实源表。

## 2026-09-02 本地验收记录

- Python 回归 58 项通过，包含行程迁移的 dry-run、重复执行、部分恢复、基线一致性和本文/CI 契约；隔离迁移 schema 均已精确删除。
- Maven `deployment` 发布包构建通过：业务模块 82 项、生成器 1 项普通测试通过。生产 Jar 包含受版本控制的生产配置，未包含本机 `application.properties`、`application.yml`、example 配置、行程集成测试类或 Testcontainers/Docker Java 测试依赖。
- 本机回环 MySQL 模式运行 45 项 Java 集成测试，其中 44 项通过；仅 Docker 完整模式的 Redis 用例按设计跳过。行程 HTTP 3 项、仓储 13 项均通过；每项测试后清空五张表与 `IT-TEST-#17-` 账号，类结束删除隔离数据库。
- 用户端 90 项测试和生产构建通过；构建仍有既有大包体积警告，不据此声称前端性能门禁通过。应用内浏览器验证未登录路由守卫、登录提示、编辑器非空渲染、桌面与 375px 无横向溢出、键盘替代排序按钮和新增安排交互，相关控制台无错误或警告。
- 当前工作树和全部可达 Git 对象秘密扫描均为 0 项发现。该结果不替代完整供应链或攻击路径安全审计。

Docker 引擎本轮不可用，因此没有把边界替身的浏览器页面冒充为“真实浏览器 + 隔离后端”的完整端到端证据；真实 MySQL/HTTP 行为由上述 Java 集成套件证明，浏览器渲染与交互由隔离前端预览证明。Docker 恢复后仍需按实施计划补跑同一浏览器的注册/登录、创建三日行程、冲突/日期收缩、状态迁移和刷新一致性旅程，清理精确批次数据并等待远端 required checks。未执行合并或部署。

## 移动端更新兼容

行程详情中的可选状态由当前快照计算，与命令提交共用 [ItineraryRules](../../business/src/main/java/com/jiawa/lyw/itinerary/domain/ItineraryRules.java) 的状态转换校验。客户端变更日程后需重新获取详情，不能沿用旧快照中的选项。

移动端更新行程概览和行程条目时，通过 POST 访问原有 PATCH 路径。两种方法共用[后端处理方法](../../business/src/main/java/com/jiawa/lyw/itinerary/api/ItineraryController.java)，沿用相同的鉴权、请求体和持久化逻辑。当前路由以控制器为准，[路由测试](../../business/src/test/java/com/jiawa/lyw/MobileUpdateMappingTests.java)验证两种方法的处理入口一致。旧服务升级前不能使用移动端新增的更新入口。
