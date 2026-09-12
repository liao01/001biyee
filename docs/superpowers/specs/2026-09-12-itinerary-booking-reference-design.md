# 行程预订参考设计

## 状态

已实现并完成本地验证，等待已授权分支推送后的 PR 检查。对应 GitHub Issue #20，父事项为 #12，依赖 #19 已完成。本阶段交付酒店、火车和航班的**预订参考**：它们帮助用户规划，但不创建订单、库存锁定、支付或退款。成员协作由 #21 单独处理，实际消费与实际到访由 #22、#23 单独处理。

## 目标与非目标

用户可在自己编辑的旅行行程中检索酒店、火车和航班参考，清楚看到来源、更新时间、参考价格与第三方跳转入口。用户选择一个行程日并确认后，系统自动创建该日的普通行程安排；被确认的预订参考以独立事实保存，并关联新建安排。

本阶段不直接对接下单、付款、退改或库存接口，不保存第三方原始响应，不把供应商专有字段加入 `itinerary` 的 HTTP、领域或数据库契约，也不伪造未配置供应商的实时结果。当前仓库没有可用的酒店、铁路或航班供应商凭据；未配置或不可用时，系统明确降级到有效缓存或手工录入。

## 正式领域语言

沿用 [CONTEXT.md](../../CONTEXT.md) 中的**预订参考**：它是用户确认后用于规划的酒店、火车或航班信息快照，不是订单、预订记录或交易。

一个已确认预订参考包含：

- 归属：`itinerary_id`、`day_id`、`item_id`；关联一个未删除的行程和由本次确认创建的普通安排项。
- 类别：`HOTEL`、`TRAIN` 或 `FLIGHT`。手工录入仍须选择这三种类别之一，不能用“手工”替代业务类别。
- 来源方式：`EXTERNAL` 或 `MANUAL`。前者带供应商名称与该供应商提供的更新时间；后者的来源名称固定为“手工录入”，更新时间为用户确认时刻。
- 展示快照：标题、简短说明、地点、可选开始/结束时间、来源名称、来源更新时间、参考价格、三位货币和可选第三方跳转链接。
- 追溯：确认会员、确认时间、创建/更新时间、确认命令标识及其规范化请求摘要。相同命令仅在会员、操作和摘要均相同时重放；其他复用必须被拒绝。

供应商候选、Redis 缓存、前端状态、供应商响应、供应商列表 ID、限流或错误详情都不是正式行程事实。行程项只持有从参考快照派生的通用标题、地点、时间、备注与预估花费；其 API 不新增来源、价格更新时间、链接或供应商标识。

## 用户流程

1. 用户在行程编辑页打开“预订参考”，选择酒店、火车或航班，填入相应的检索条件和要加入的行程日。
2. 服务端验证该用户拥有该行程，并通过供应商无关搜索端口获取标准化候选。每张卡片显示来源、更新时间、参考价格、货币和第三方入口。
3. 用户点击“加入第 N 天”，提交命令 UUID、当前行程版本与短期候选凭据。后端验证凭据中的标准化候选；手工入口只接受手工字段。随后在同一事务中创建普通行程安排、保存预订参考，并递增行程版本。
4. 同一命令重试返回第一次成功的安排和参考，不能重复创建；版本冲突按现有行程编辑器语义提示重新加载。
5. 供应商无法调用时，优先返回仍在有效窗口内的标准化缓存，并显示其原始更新时间和“缓存结果”。没有有效缓存时响应 `MANUAL_REQUIRED`，前端展示手工录入表单，用户仍可完成第 3 步。

## 模块边界

新增 `bookingreference` 深模块，包含 `api`、`application`、`domain` 和 `infrastructure`。对外只暴露 `BookingReferenceApplicationService`；供应商 HTTP DTO、缓存键、缓存序列化和 MyBatis 行对象只存在于本模块基础设施中。

`bookingreference` 通过 `itinerary.application` 的新正式接口 `ItineraryArrangementApplicationService` 读取受控的行程日上下文并追加普通安排。该接口只接收已规范化的 `title`、`placeName`、可选起止时间、备注、预估花费以及命令边界；不得接受来源、供应商 ID、链接、原始价格明细或任意 JSON。它复用行程负责人的访问控制、命令幂等、乐观锁和事务。

禁止 `bookingreference` 依赖 `itinerary.infrastructure`、Mapper、行对象或 SQL；禁止 `itinerary` 依赖 `bookingreference` 的内部实现。架构测试需要同时验证这两条规则和“行程 HTTP 模型不包含预订供应商字段”。

## 数据模型与迁移

新增 `itinerary_booking_reference`，由 `bookingreference` 模块拥有：

```sql
CREATE TABLE itinerary_booking_reference (
    id BIGINT NOT NULL,
    itinerary_id BIGINT NOT NULL,
    itinerary_day_id BIGINT NOT NULL,
    item_id BIGINT NOT NULL,
    reference_type VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    source_kind VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    source_name VARCHAR(100) NOT NULL,
    source_updated_at DATETIME(3) NOT NULL,
    title VARCHAR(200) NOT NULL,
    summary VARCHAR(500) NULL,
    place_name VARCHAR(200) NULL,
    start_at DATETIME(3) NULL,
    end_at DATETIME(3) NULL,
    reference_price DECIMAL(12,2) NULL,
    currency CHAR(3) CHARACTER SET ascii COLLATE ascii_bin NULL,
    external_url VARCHAR(2048) NULL,
    confirmation_command_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    request_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    confirmed_by_member_id BIGINT NOT NULL,
    confirmed_at DATETIME(3) NOT NULL,
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_itinerary_booking_reference_command (confirmation_command_id),
    UNIQUE KEY uk_itinerary_booking_reference_item (item_id),
    KEY idx_itinerary_booking_reference_itinerary_day (itinerary_id, itinerary_day_id, id),
    CONSTRAINT fk_itinerary_booking_reference_itinerary FOREIGN KEY (itinerary_id)
        REFERENCES itinerary (id) ON DELETE CASCADE ON UPDATE RESTRICT,
    CONSTRAINT fk_itinerary_booking_reference_day FOREIGN KEY (itinerary_day_id)
        REFERENCES itinerary_day (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_itinerary_booking_reference_item FOREIGN KEY (item_id)
        REFERENCES itinerary_item (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_itinerary_booking_reference_member FOREIGN KEY (confirmed_by_member_id)
        REFERENCES member (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT chk_itinerary_booking_reference_type
        CHECK (reference_type IN ('HOTEL', 'TRAIN', 'FLIGHT')),
    CONSTRAINT chk_itinerary_booking_reference_source_kind
        CHECK (source_kind IN ('EXTERNAL', 'MANUAL')),
    CONSTRAINT chk_itinerary_booking_reference_price
        CHECK (reference_price IS NULL OR reference_price >= 0),
    CONSTRAINT chk_itinerary_booking_reference_currency
        CHECK ((reference_price IS NULL AND currency IS NULL)
            OR (reference_price IS NOT NULL AND currency REGEXP '^[A-Z]{3}$')),
    CONSTRAINT chk_itinerary_booking_reference_time
        CHECK (start_at IS NULL OR end_at IS NULL OR end_at >= start_at),
    CONSTRAINT chk_itinerary_booking_reference_hash
        CHECK (request_hash REGEXP '^[0-9a-f]{64}$')
);
```

应用层必须确认日程日和安排项确实属于同一个已锁定行程；不能仅依赖独立外键。升级脚本 `20260912_itinerary_booking_reference.sql` 与空库基线同步，沿用 `MigrationSpec`，默认 dry-run、显式 apply、可重复收敛、差异统计和旧命名残留检查。它只创建结构，不写入任何参考或缓存数据。

## 搜索、缓存与供应商适配

`BookingReferenceSearchGateway` 是唯一的外部搜索端口。供应商适配器输出统一候选：类别、标题、摘要、地点、时间、来源名称、来源更新时间、参考价格/币种和跳转链接；原始响应字段会在适配器内丢弃。

第一版配置化供应商适配器使用固定的合作方契约：向 `${BOOKING_REFERENCE_PROVIDER_BASE_URL}/v1/booking-references/search` 发送带 `Authorization: Bearer ${BOOKING_REFERENCE_PROVIDER_TOKEN}` 的 JSON `POST`，请求仅含 `type`、`origin`、`destination`、`startDate`、`endDate` 和 `limit`；响应是 `{"items":[{"type":"HOTEL","title":"…","summary":"…","placeName":"…","startAt":"ISO-8601 或 null","endAt":"ISO-8601 或 null","sourceUpdatedAt":"ISO-8601","referencePrice":123.45,"currency":"CNY","externalUrl":"https://…"}]}`。`sourceName` 不相信上游响应，而是从后端 `BOOKING_REFERENCE_PROVIDER_SOURCE_NAME` 配置注入。合作方不符合这个契约或返回未知字段类型时按供应商不可用处理。没有实际供应商凭据时，本地与生产环境均只进入缓存/手工降级，不把测试替身结果标为实时第三方结果。

每类查询都有最小输入：酒店需要目的地及入住日期；火车/航班需要出发地、目的地及出发日期。服务端限制长度、日期范围、每次返回数量和 HTTP 响应大小，并为调用设置连接/响应超时、有限并发和至多一次安全重试。

Redis 使用 `booking-reference:search:v1:<sha256>` 缓存规范化查询后的统一候选，不保存访问令牌、会员 ID、原始查询文本或供应商原始 JSON。成功结果五分钟内为新鲜缓存；供应商失败时，可使用不超过三十分钟的有效缓存，响应标记 `CACHED` 与 `stale=true`。缓存读写、反序列化或清理失败等同未命中，不能中断手工录入。没有供应商配置、实时调用失败且无有效缓存时，返回 `MANUAL_REQUIRED` 而不是编造结果。

每个外部候选同时携带短期、签名的 `candidateToken`；令牌只编码已规范化的候选快照、类别、来源和到期时间，不含供应商原始 JSON 或密钥。确认接口只接受该令牌，服务端用仅后端可见的签名密钥校验它，以避免客户端伪造“外部来源”或修改价格、链接。手工接口不接受令牌，来源方式固定为 `MANUAL`，并按独立字段约束校验。令牌密钥与供应商凭据一样由环境变量注入。

生产供应商凭据和基础 URL 仅由服务端环境变量 `BOOKING_REFERENCE_PROVIDER_BASE_URL`、`BOOKING_REFERENCE_PROVIDER_TOKEN`、`BOOKING_REFERENCE_PROVIDER_SOURCE_NAME` 和 `BOOKING_REFERENCE_CANDIDATE_SIGNING_KEY` 注入；超时、最大响应和缓存窗口分别使用 `BOOKING_REFERENCE_CONNECT_TIMEOUT`、`BOOKING_REFERENCE_RESPONSE_TIMEOUT`、`BOOKING_REFERENCE_MAX_RESPONSE_BYTES`、`BOOKING_REFERENCE_FRESH_TTL`、`BOOKING_REFERENCE_FALLBACK_TTL`。配置示例只提供占位值；真实凭据不进入仓库、日志、HTTP 响应或 `VITE_` 变量。测试使用隔离的 HTTP 替身与 Redis 容器，覆盖实时、缓存和无可用来源场景。

## HTTP 契约

所有端点沿用 Bearer 身份、`CommonResp` 外壳和 `Cache-Control: no-store`。

| 方法与路径 | 行为 |
| --- | --- |
| `GET /web/itineraries/{itineraryId}/booking-references/search` | 按 `type` 与该类别必需查询参数返回 `LIVE`、`CACHED` 或 `MANUAL_REQUIRED`，以及已规范化候选。 |
| `GET /web/itineraries/{itineraryId}/booking-references` | 返回该用户有权限读取的已确认预订参考；不重放供应商原始字段。 |
| `POST /web/itineraries/{itineraryId}/booking-references/confirm` | 使用 `commandId`、`expectedVersion`、`dayId` 和 `candidateToken` 确认外部结果并创建普通安排。 |
| `POST /web/itineraries/{itineraryId}/booking-references/manual` | 使用相同命令边界确认手工录入并创建普通安排；来源固定为“手工录入”。 |

确认响应返回参考 ID、安排 ID、行程 ID、新版本和 `replayed`。服务端先验证候选令牌签名并从候选或手工字段计算规范化摘要；对于已存在的同命令，只有同一会员和同一摘要可返回重放结果，令牌到期不应破坏这种合法重试。搜索和读取响应中的候选/参考均只使用供应商无关字段；现有 `/web/itineraries/**` 核心快照契约不扩展为供应商字段载体。

## 错误与验收

- 无效类别、日期、地点、价格、货币、`https` 链接或候选令牌返回稳定的 400 领域错误；未认证沿用身份模块响应。
- 无权限或不存在的行程不暴露其参考，使用既有行程访问语义；不属于该行程或已删除的日程日不得确认。
- 外部服务错误只形成 `CACHED` 或 `MANUAL_REQUIRED` 搜索状态，不修改任何正式行程。
- 事务任一步失败时，既不留下孤立预订参考，也不留下重复行程安排。

验收测试必须证明：三种外部类别均呈现来源、更新时间与参考价格；确认才写入参考并创建安排；缓存和手工降级均可继续规划；行程核心 API 与数据库不含供应商字段；重复命令、版本冲突、权限、迁移收敛、Redis 故障和架构边界均得到覆盖。
