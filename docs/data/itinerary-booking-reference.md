# 行程预订参考数据链路

本文定义 #20“预订参考”的事实源、边界、恢复和安全口径。预订参考用于帮助用户规划酒店、火车或航班；它不是订单、库存锁定、支付、退款或实际消费记录。

## 事实源与模块边界

- MySQL 表 `itinerary_booking_reference` 是确认后预订参考快照的唯一事实源。其正式升级脚本是 [`20260912_itinerary_booking_reference.sql`](../../sql/migrations/20260912_itinerary_booking_reference.sql)，新库的同一表契约位于 [`travel_share.sql`](../../sql/travel_share.sql)。
- 行程核心表仍只保存普通行程和通用安排项；预订参考确认后通过 [`ItineraryArrangementApplicationService`](../../business/src/main/java/com/jiawa/lyw/itinerary/application/ItineraryArrangementApplicationService.java) 追加一项普通安排。行程核心 HTTP 模型、领域模型和表中不写入来源、供应商 ID、外部链接、原始响应或更新时间。
- [`BookingReferenceApplicationService`](../../business/src/main/java/com/jiawa/lyw/bookingreference/application/BookingReferenceApplicationService.java) 是预订参考的正式应用边界。该模块只能依赖行程的正式应用接口，不能访问行程 Mapper、行对象或 SQL；ArchUnit 回归测试负责阻止这种回流。
- `booking-reference:search:v1:<sha256>` Redis 键、候选令牌、前端状态及供应商 HTTP 响应都可丢弃并重建。Redis 只保存已规范化候选，不保存会员 ID、候选令牌、原始查询文本或供应商原始 JSON。

## 直连供应商

通用 HTTP 供应商和直连模式互斥。直连参数见 [环境变量示例](../../.env.example)，服务端装配见 [BookingReferenceConfiguration](../../business/src/main/java/com/jiawa/lyw/config/BookingReferenceConfiguration.java)，外部字段、计费保护与只读工具名单见 [TravelMcpGateway](../../business/src/main/java/com/jiawa/lyw/bookingreference/infrastructure/TravelMcpGateway.java)。

道旅大陆节点只接收目的城市、入住日期、晚数和结果上限。退房日缺省或与入住日相同时按一晚查询。展示整段住宿的起价，缺价时保留空值。加入行程只保存参考，不创建订单。

飞友按出发地、目的地和出发日期查询。航班需要 IATA 城市代码，适配器支持部分中文城市名。飞友火车和航班共享北京时间自然日额度。生产必须挂载可写的独立持久目录，所有实例共用。名额文件只含日期和序号，创建后即计入，失败也不退还。启用前须计入当日手工试跑的名额。目录不可用、缺少相应密钥或响应异常时使用既有降级流程。缓存命中不访问供应商。

飞友当前通过 MCP 文本返回带前缀的字典。适配器按类别区分车次与航班，处理火车查询的内层数据，并在解析前只转换引号外的空值及布尔值。不得执行供应商文本。车次以实际出发和到达站展示，航班以机场展示，无法确认的价格留空，税费不得充当票价。可用性和成交价以购票渠道为准。相关回归见 [TravelMcpGatewayTests](../../business/src/test/java/com/jiawa/lyw/bookingreference/infrastructure/TravelMcpGatewayTests.java)。

## 检索、确认与恢复

检索必须指定目标行程日与 `HOTEL`、`TRAIN` 或 `FLIGHT` 类别。酒店需要目的地和日期；火车、航班还需要出发地。服务端验证行程负责人及日程日归属后，返回 `LIVE`、`CACHED` 或 `MANUAL_REQUIRED`：

- 成功查询的候选五分钟内为新鲜缓存；实时来源失败时，最多可使用三十分钟内的有效缓存，并标记为缓存结果。
- 没有有效缓存、未配置供应商或供应商不可用时，系统返回 `MANUAL_REQUIRED`，不伪造实时结果。用户可继续手工录入供应商无关的标题、地点、可选时间及参考价。
- 外部候选只能用短期签名候选令牌确认；手工确认不接受令牌，来源固定为 `MANUAL`。令牌或手工字段只形成确认快照，不把供应商专有数据扩散到行程核心。

外部和手工确认都使用 UUID、期望行程版本、负责人校验和规范化请求摘要。确认应用服务在同一 `READ_COMMITTED` 事务中调用正式行程追加接口、写入 `itinerary_booking_reference`，并依赖既有行程命令结果完成重放。任一步失败会整体回滚；同一成员以相同命令和摘要重试只返回原结果，不重复创建安排或参考。手工快照的服务器确认时间不参与手工重放摘要，以保证合法重试稳定。

## 安全与配置

供应商基础 URL、访问令牌、候选签名密钥、超时、响应上限、缓存窗口和最大结果数由 [`BookingReferenceProperties`](../../business/src/main/java/com/jiawa/lyw/config/BookingReferenceProperties.java) 统一定义。环境变量名称以根目录 [`.env.example`](../../.env.example) 为准，包括：

- `BOOKING_REFERENCE_PROVIDER_BASE_URL`
- `BOOKING_REFERENCE_PROVIDER_TOKEN`
- `BOOKING_REFERENCE_PROVIDER_SOURCE_NAME`
- `BOOKING_REFERENCE_CANDIDATE_SIGNING_KEY`
- `BOOKING_REFERENCE_CONNECT_TIMEOUT`
- `BOOKING_REFERENCE_RESPONSE_TIMEOUT`
- `BOOKING_REFERENCE_MAX_RESPONSE_BYTES`
- `BOOKING_REFERENCE_MAX_RESULTS`
- `BOOKING_REFERENCE_FRESH_TTL`
- `BOOKING_REFERENCE_FALLBACK_TTL`

令牌和签名密钥只可注入被 Git 忽略的本机配置或部署环境；示例文件只使用占位值。没有 `VITE_BOOKING_REFERENCE_*` 变量，前端不会收到供应商访问令牌或候选签名密钥。日志、HTTP 错误和文档不记录供应商原始响应或凭据。

## 迁移与测试

迁移默认只输出 dry-run 差异；仅显式设置 `@apply_itinerary_booking_reference_migration = 1` 时，才会收敛空表的缺失结构。若已存在业务行，任何结构缺失或同名错误对象都会在写入前无副作用地中止。该迁移不导入、伪造或删除历史预订数据；生产操作仍需独立备份与授权。

后端 HTTP 回归 [`BookingReferenceHttpIT`](../../business/src/test/java/com/jiawa/lyw/bookingreference/api/BookingReferenceHttpIT.java) 与仓储、Redis、迁移测试只创建 `IT-TEST-#20-BOOKING-` 标识的数据或隔离 Testcontainers 组件，并在结束时精确清理。前端面板测试验证来源、更新时间、参考价、缓存提示、`MANUAL_REQUIRED` 手工降级、确认禁用与重新读取正式行程快照。
