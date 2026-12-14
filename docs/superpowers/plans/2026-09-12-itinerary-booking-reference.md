# 行程预订参考 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 交付可检索、可确认加入每日行程、可在外部服务故障时使用缓存或手工录入的酒店、火车与航班预订参考能力。

**Architecture:** 新增 `bookingreference` 深模块。MySQL 保存用户确认后的供应商无关参考快照；Redis 仅保存标准化检索缓存；供应商 HTTP 响应只能停留在适配器中。模块通过 `itinerary.application.ItineraryArrangementApplicationService` 创建普通行程项，禁止触及 `itinerary` 的 Mapper、行对象或 SQL，从而保证供应商字段不进入正式行程接口。

**Tech Stack:** Java 17、Spring Boot 3、MyBatis、MySQL 8、Spring Data Redis、Jackson、ArchUnit、JUnit 5/Testcontainers、Vue 3、Vite、Vitest。

**Spec:** `docs/superpowers/specs/2026-09-12-itinerary-booking-reference-design.md`

## Global Constraints

- 后端保持单一 Spring Boot 部署单元；跨模块仅依赖正式应用接口，绝不依赖其他模块的 Mapper、行对象、SQL 或基础设施实现。
- MySQL 是确认后预订参考的唯一事实源；Redis、供应商响应、候选令牌和前端状态均可丢弃重建。
- `itinerary` 的领域模型、HTTP 请求/响应与表结构不得新增来源、供应商 ID、外部链接、原始响应或供应商价格字段。
- 所有确认写入复用 UUID、乐观版本、行程负责人校验和一个事务；同一命令重试不能创建第二条安排或第二条参考。
- 生产供应商地址、访问令牌和候选签名密钥仅由被 Git 忽略的环境配置注入；示例配置只放占位值，`VITE_` 变量不含秘密。
- 未配置供应商、供应商超时/限流/失败、Redis 故障或无有效缓存时，不得伪造实时结果；必须允许手工录入继续规划。
- 迁移默认 dry-run，只有显式 `@apply_itinerary_booking_reference_migration = 1` 才收敛空表缺失对象；存在业务行的结构漂移必须无副作用地失败。
- 测试只使用 Testcontainers 与随机、可清理的 `IT-TEST-#20-BOOKING-` 数据；不得连接用户的数据库、Redis、Dify 或生产供应商。

---

## File Structure

| 路径 | 责任 |
| --- | --- |
| `business/src/main/java/com/jiawa/lyw/itinerary/application/ItineraryArrangementApplicationService.java` | `bookingreference` 唯一可用的行程追加/日程上下文正式边界。 |
| `business/src/main/java/com/jiawa/lyw/itinerary/application/DefaultItineraryApplicationService.java` | 在既有事务、负责人校验、命令哈希与版本检查中实现上述边界。 |
| `business/src/main/java/com/jiawa/lyw/bookingreference/domain/*` | 参考类别、来源方式、搜索状态、标准化候选、已确认快照和稳定错误。 |
| `business/src/main/java/com/jiawa/lyw/bookingreference/application/*` | 搜索端口、缓存端口、候选令牌、仓储端口和确认用例。 |
| `business/src/main/java/com/jiawa/lyw/bookingreference/infrastructure/*` | MyBatis、Redis、配置化 HTTP 供应商适配器与 Spring 装配。 |
| `business/src/main/java/com/jiawa/lyw/bookingreference/api/*` | `/web/itineraries/{id}/booking-references/**` 的 DTO、控制器和异常映射。 |
| `business/src/main/java/com/jiawa/lyw/config/BookingReferenceProperties.java` | 后端供应商、超时、缓存时限和候选签名配置的唯一配置事实源。 |
| `sql/migrations/20260912_itinerary_booking_reference.sql` | 可重复、可审计的 `itinerary_booking_reference` 增量迁移。 |
| `sql/travel_share.sql` | 新空库的同一正式表契约。 |
| `tests/scripts/migration_specs.py` 与 `tests/scripts/test_itinerary_booking_reference_migration.py` | 迁移定位、dry-run、收敛、漂移与基线一致性回归。 |
| `business/src/test/java/com/jiawa/lyw/bookingreference/**` | 领域、应用、Redis、控制器和隔离 HTTP 集成测试。 |
| `business/src/test/java/com/jiawa/lyw/architecture/BookingReferenceModuleBoundaryTests.java` | 阻止模块边界与供应商字段回流。 |
| `web/src/modules/itinerary-booking-reference/*` | HTTP 适配器、纯状态逻辑、预订参考面板与 Vitest。 |
| `web/src/modules/itinerary/ItineraryEditor.vue` | 仅负责挂载面板、注入 API、在确认后刷新行程快照。 |
| `docs/data/itinerary-booking-reference.md`、`docs/data/itinerary.md`、`.env.example`、`business/src/main/resources/application.properties.example` | 正式数据链路、聚合边界和安全配置说明。 |

## Public Interfaces

### 行程模块暴露的最小边界

```java
public interface ItineraryArrangementApplicationService {
    record ReferenceDay(long itineraryId, long dayId, LocalDate date, String baseCurrency) {}

    ReferenceDay requireReferenceDay(long actorMemberId, long itineraryId, long dayId);

    ItineraryCommands.CommandResult appendReferenceItem(
            long actorMemberId,
            long itineraryId,
            ItineraryCommands.CommandEnvelope<ItineraryCommands.AddItem> command
    );
}
```

`requireReferenceDay` 必须按既有“无权/不存在均为 not found”的口径验证负责人和日程日归属。`appendReferenceItem` 只能代理既有 `addItem`，由 `AddItem` 的通用字段决定写入内容，且使用同一 `commandId`、`expectedVersion` 与数据库事务。

### 预订参考模块的公开边界

```java
public interface BookingReferenceApplicationService {
    BookingReferenceModels.SearchResponse search(
            long actorMemberId, long itineraryId, BookingReferenceModels.SearchQuery query);
    List<BookingReferenceModels.ConfirmedReference> list(long actorMemberId, long itineraryId);
    BookingReferenceModels.ConfirmationResult confirmExternal(
            long actorMemberId, long itineraryId, BookingReferenceModels.ConfirmExternal command);
    BookingReferenceModels.ConfirmationResult confirmManual(
            long actorMemberId, long itineraryId, BookingReferenceModels.ConfirmManual command);
}
```

`SearchQuery` 必须包含 `targetDayId`，其 `type` 只能为 `HOTEL`、`TRAIN` 或 `FLIGHT`；酒店要求 `destination`、`startDate`，火车/航班要求 `origin`、`destination`、`startDate`。`ConfirmExternal` 只含 `UUID commandId`、`long expectedVersion`、`long dayId` 和签名 `candidateToken`；`ConfirmManual` 包含同一命令边界及已验证的供应商无关手工快照。

---

### Task 1: 建立领域契约与边界回归测试

**Files:**
- Create: `business/src/main/java/com/jiawa/lyw/bookingreference/domain/BookingReferenceModels.java`
- Create: `business/src/main/java/com/jiawa/lyw/bookingreference/domain/BookingReferenceError.java`
- Create: `business/src/main/java/com/jiawa/lyw/bookingreference/domain/BookingReferenceException.java`
- Create: `business/src/main/java/com/jiawa/lyw/bookingreference/domain/ProviderUnavailableException.java`
- Create: `business/src/main/java/com/jiawa/lyw/bookingreference/application/BookingReferenceApplicationService.java`
- Create: `business/src/main/java/com/jiawa/lyw/bookingreference/application/BookingReferenceSearchGateway.java`
- Create: `business/src/main/java/com/jiawa/lyw/bookingreference/application/BookingReferenceSearchCache.java`
- Create: `business/src/main/java/com/jiawa/lyw/bookingreference/application/BookingReferenceRepository.java`
- Create: `business/src/main/java/com/jiawa/lyw/bookingreference/application/BookingReferenceCommandHasher.java`
- Create: `business/src/test/java/com/jiawa/lyw/bookingreference/domain/BookingReferenceModelsTests.java`
- Create: `business/src/test/java/com/jiawa/lyw/bookingreference/application/BookingReferenceCommandHasherTests.java`
- Create: `business/src/test/java/com/jiawa/lyw/architecture/BookingReferenceModuleBoundaryTests.java`

**Consumes:** #17 的 `ItineraryCommands.AddItem` 与 #19 的 ArchUnit 测试模式。

**Produces:** 供应商无关的类型、端口与错误模型；后续任务只能从 `bookingreference.application` 和 `itinerary.application` 交互。

- [x] **Step 1: 写领域验证与 ArchUnit 的失败测试。**

```java
@Test
void hotelRequiresDestinationAndCheckInDate() {
    assertThrows(BookingReferenceException.class, () ->
        new SearchQuery(ReferenceType.HOTEL, 30L, null, "杭州", null, null, 10));
}

@ArchTest
static final ArchRule bookingModuleDoesNotDependOnItineraryInfrastructure = noClasses()
    .that().resideInAPackage("..bookingreference..")
    .should().dependOnClassesThat().resideInAPackage("..itinerary.infrastructure..");
```

- [x] **Step 2: 运行测试，确认当前缺少模型和边界。**

Run: `mvn --batch-mode --no-transfer-progress -pl business "-Dtest=com.jiawa.lyw.bookingreference.domain.BookingReferenceModelsTests,com.jiawa.lyw.architecture.BookingReferenceModuleBoundaryTests" test`

Expected: FAIL，测试类或模型尚不存在。

- [x] **Step 3: 实现最小供应商无关模型。**

```java
public enum ReferenceType { HOTEL, TRAIN, FLIGHT }
public enum SourceKind { EXTERNAL, MANUAL }
public enum SearchStatus { LIVE, CACHED, MANUAL_REQUIRED }

public record SearchQuery(
        ReferenceType type, long targetDayId, String origin, String destination,
        LocalDate startDate, LocalDate endDate, int limit) { }

public record CandidateDraft(
        ReferenceType type, String title, String summary,
        String placeName, Instant startAt, Instant endAt, SourceKind sourceKind,
        String sourceName, Instant sourceUpdatedAt, BigDecimal referencePrice,
        String currency, URI externalUrl) { }

public record Candidate(String candidateToken, CandidateDraft value) { }
public record CachedSearch(List<CandidateDraft> candidates, Instant freshUntil, Instant validUntil) { }
public record SearchCacheKey(String sha256) { }

public record VerifiedCandidate(CandidateDraft candidate, Instant expiresAt) { }
```

`CandidateDraft` 构造器固定校验最大长度、非负价格、三位大写货币、`https` 链接和时间先后；`MANUAL` 不得携带外部链接。领域包只依赖 Java 标准库与本包。

- [x] **Step 4: 实现端口与稳定错误。**

```java
public interface BookingReferenceSearchGateway {
    List<CandidateDraft> search(SearchQuery query) throws ProviderUnavailableException;
}

public interface BookingReferenceSearchCache {
    Optional<CachedSearch> find(SearchCacheKey key);
    void put(SearchCacheKey key, CachedSearch value, Duration ttl);
}
```

`ProviderUnavailableException` 是 `BookingReferenceException` 的专用子类，只能由供应商/缓存基础设施使用。`BookingReferenceCommandHasher` 使用 UTF-8、稳定字段顺序和 SHA-256 产生小写十六进制摘要，并由 `hashExternal(long actorId, long itineraryId, long dayId, CandidateDraft candidate)` 与对应手工输入方法复用。错误枚举至少包含 `INVALID_SEARCH_QUERY`、`INVALID_REFERENCE`、`INVALID_CANDIDATE_TOKEN`、`REFERENCE_DAY_NOT_FOUND` 与 `PROVIDER_UNAVAILABLE`；异常处理将在 Task 5 映射到 HTTP。

- [x] **Step 5: 运行领域与架构测试。**

Run: `mvn --batch-mode --no-transfer-progress -pl business "-Dtest=com.jiawa.lyw.bookingreference.domain.BookingReferenceModelsTests,com.jiawa.lyw.architecture.BookingReferenceModuleBoundaryTests" test`

Expected: PASS；模型拒绝非法类别/日期/价格/货币/URL，架构测试覆盖 `bookingreference -> itinerary.infrastructure`、`bookingreference -> itinerarymap.infrastructure` 和非供应商适配器 -> 供应商 DTO 的禁止依赖。

- [x] **Step 6: 提交本任务。**

```bash
git add business/src/main/java/com/jiawa/lyw/bookingreference \
  business/src/test/java/com/jiawa/lyw/bookingreference \
  business/src/test/java/com/jiawa/lyw/architecture/BookingReferenceModuleBoundaryTests.java
git commit -m "feat: define booking reference domain boundary"
```

### Task 2: 在行程模块提供受控的参考安排边界

**Files:**
- Create: `business/src/main/java/com/jiawa/lyw/itinerary/application/ItineraryArrangementApplicationService.java`
- Modify: `business/src/main/java/com/jiawa/lyw/itinerary/application/DefaultItineraryApplicationService.java`
- Modify: `business/src/main/java/com/jiawa/lyw/itinerary/infrastructure/ItineraryConfiguration.java`
- Create: `business/src/test/java/com/jiawa/lyw/itinerary/application/DefaultItineraryApplicationServiceTests.java`
- Modify: `business/src/test/java/com/jiawa/lyw/architecture/ItineraryModuleBoundaryTests.java`

**Consumes:** Task 1 的“只用正式应用接口”边界与既有行程命令/版本实现。

**Produces:** `ReferenceDay` 与 `appendReferenceItem`；Task 5 只可注入该接口，不能注入 Mapper 或 `DefaultItineraryApplicationService`。

- [x] **Step 1: 增加失败测试，验证日程归属与命令重放。**

```java
@Test
void appendReferenceItemUsesExistingCommandIdempotencyAndVersionChecks() {
    var first = arrangements.appendReferenceItem(42L, itineraryId,
        envelope("00000000-0000-0000-0000-000000002001", 1L, addItem(dayId)));
    var replay = arrangements.appendReferenceItem(42L, itineraryId,
        envelope("00000000-0000-0000-0000-000000002001", 1L, addItem(dayId)));
    assertTrue(replay.replayed());
    assertEquals(first.itemId(), replay.itemId());
}
```

- [x] **Step 2: 运行行程局部测试，确认接口尚不存在。**

Run: `mvn --batch-mode --no-transfer-progress -pl business "-Dtest=com.jiawa.lyw.itinerary.application.DefaultItineraryApplicationServiceTests" test`

Expected: FAIL，`ItineraryArrangementApplicationService` 未定义。

- [x] **Step 3: 实现最薄的正式适配层。**

```java
public final class DefaultItineraryApplicationService
        implements ItineraryApplicationService, ItineraryArrangementApplicationService {
    @Override
    public ReferenceDay requireReferenceDay(long actorMemberId, long itineraryId, long dayId) {
        ItineraryModels.Snapshot snapshot = get(actorMemberId, itineraryId);
        ItineraryModels.Day day = snapshot.days().stream().filter(value -> value.id() == dayId)
            .findFirst().orElseThrow(DefaultItineraryApplicationService::dayNotFound);
        return new ReferenceDay(itineraryId, day.id(), day.date(), snapshot.baseCurrency().getCurrencyCode());
    }

    @Override
    public CommandResult appendReferenceItem(long actorMemberId, long itineraryId,
            CommandEnvelope<AddItem> command) {
        return addItem(actorMemberId, itineraryId, command);
    }
}
```

使用已有锁定、权限、哈希和事务路径；不要新建第二套命令表或在 `itinerary` 里引入预订字段。

- [x] **Step 4: 调整配置暴露同一个实现 Bean。**

使 `ItineraryConfiguration` 的 Bean 返回 `DefaultItineraryApplicationService` 实例，确保 `ItineraryApplicationService` 与 `ItineraryArrangementApplicationService` 注入到同一状态/事务实现，而不是两个重复服务。

- [x] **Step 5: 运行局部回归与架构测试。**

Run: `mvn --batch-mode --no-transfer-progress -pl business "-Dtest=com.jiawa.lyw.itinerary.application.DefaultItineraryApplicationServiceTests,com.jiawa.lyw.architecture.ItineraryModuleBoundaryTests" test`

Expected: PASS；无权日程、跨行程日程与版本冲突均不能追加条目；同 UUID 正常重放。

- [x] **Step 6: 提交本任务。**

```bash
git add business/src/main/java/com/jiawa/lyw/itinerary/application \
  business/src/main/java/com/jiawa/lyw/itinerary/infrastructure/ItineraryConfiguration.java \
  business/src/test/java/com/jiawa/lyw/itinerary
git commit -m "feat: expose itinerary arrangement boundary"
```

### Task 3: 实现预订参考表、迁移收敛与 MyBatis 仓储

**Files:**
- Create: `sql/migrations/20260912_itinerary_booking_reference.sql`
- Modify: `sql/travel_share.sql`
- Modify: `tests/scripts/migration_specs.py`
- Create: `tests/scripts/test_itinerary_booking_reference_migration.py`
- Create: `business/src/main/java/com/jiawa/lyw/bookingreference/infrastructure/BookingReferenceMapper.java`
- Create: `business/src/main/java/com/jiawa/lyw/bookingreference/infrastructure/BookingReferenceRows.java`
- Create: `business/src/main/java/com/jiawa/lyw/bookingreference/infrastructure/MyBatisBookingReferenceRepository.java`
- Create: `business/src/test/java/com/jiawa/lyw/bookingreference/infrastructure/MyBatisBookingReferenceRepositoryIT.java`

**Consumes:** Task 1 的 `ConfirmedReference` 与仓储端口；Task 2 返回的 `itemId` 和行程 ID。

**Produces:** 能按行程读取、按确认命令去重、按 `item_id` 一对一保存参考快照的 MySQL 事实源。

- [x] **Step 1: 写迁移与仓储失败测试。**

```python
def test_apply_converges_and_is_repeatable(self):
    first = run_sql_script(mysql, schema, MIGRATION_PATH, BOOKING_REFERENCE_MIGRATION, apply=True)
    second = run_sql_script(mysql, schema, MIGRATION_PATH, BOOKING_REFERENCE_MIGRATION, apply=True)
    for report in (first, second):
        self.assertIn("missing_table_count\\t0", report)
        self.assertIn("legacy_column_count\\t0", report)
```

```java
assertThat(repository.findByConfirmationCommand(commandId)).isEmpty();
repository.insert(reference);
assertThat(repository.findByItinerary(itineraryId)).containsExactly(reference);
```

- [x] **Step 2: 运行迁移测试，确认尚无升级脚本。**

Run: `python -m unittest tests.scripts.test_itinerary_booking_reference_migration -v`

Expected: FAIL，迁移规格和 SQL 文件尚不存在。

- [x] **Step 3: 按规格实现迁移与基线。**

创建 `itinerary_booking_reference`，精确实现规格中的字段、`confirmation_command_id`、`request_hash`、`confirmed_by_member_id`、`uk_itinerary_booking_reference_command`、`uk_itinerary_booking_reference_item`、日程索引、四条外键和类别/来源/价格/货币/时间/请求摘要 CHECK。迁移必须像 `20260905_itinerary_daily_map.sql` 一样：先登记期望字段/索引/外键/CHECK，dry-run 输出缺失和漂移数量，空表收敛，非空不完整表或任何同名错误对象中止且不改结构；最后输出 `missing_*_count`、`legacy_column_count` 和例程清理结果。

- [x] **Step 4: 实现 MyBatis 仓储。**

```java
public interface BookingReferenceRepository {
    Optional<ConfirmedReference> findByConfirmationCommand(UUID commandId);
    List<ConfirmedReference> findByItinerary(long itineraryId);
    void insert(NewConfirmedReference reference);
}
```

`ConfirmedReference` 与 `NewConfirmedReference` 都携带 `confirmedByMemberId` 和小写十六进制 `requestHash`。所有查询使用 `itinerary_id`、`confirmation_command_id` 或 `item_id`；不存储供应商 JSON、候选令牌或缓存数据。插入前应用层保证日程与条目同属锁定行程，唯一键只作为并发最后防线。

- [x] **Step 5: 运行迁移和隔离仓储测试。**

Run: `python -m unittest tests.scripts.test_itinerary_booking_reference_migration -v`

Run: `mvn --batch-mode --no-transfer-progress -pl business "-Dtest=com.jiawa.lyw.bookingreference.infrastructure.MyBatisBookingReferenceRepositoryIT" test`

Expected: PASS；dry-run 无写入、两次 apply 收敛、空表可修复、非空漂移被拒绝；仓储按稳定顺序读取且唯一命令不会产生重复事实。

- [x] **Step 6: 提交本任务。**

```bash
git add sql/migrations/20260912_itinerary_booking_reference.sql sql/travel_share.sql \
  tests/scripts/migration_specs.py tests/scripts/test_itinerary_booking_reference_migration.py \
  business/src/main/java/com/jiawa/lyw/bookingreference/infrastructure \
  business/src/test/java/com/jiawa/lyw/bookingreference/infrastructure
git commit -m "feat: persist confirmed booking references"
```

### Task 4: 实现配置化供应商、缓存与候选令牌

**Files:**
- Create: `business/src/main/java/com/jiawa/lyw/config/BookingReferenceProperties.java`
- Create: `business/src/main/java/com/jiawa/lyw/config/BookingReferenceConfiguration.java`
- Create: `business/src/main/java/com/jiawa/lyw/bookingreference/application/CandidateTokenService.java`
- Create: `business/src/main/java/com/jiawa/lyw/bookingreference/application/DefaultCandidateTokenService.java`
- Create: `business/src/main/java/com/jiawa/lyw/bookingreference/infrastructure/RedisBookingReferenceSearchCache.java`
- Create: `business/src/main/java/com/jiawa/lyw/bookingreference/infrastructure/HttpBookingReferenceSearchGateway.java`
- Create: `business/src/test/java/com/jiawa/lyw/bookingreference/application/DefaultCandidateTokenServiceTests.java`
- Create: `business/src/test/java/com/jiawa/lyw/bookingreference/infrastructure/RedisBookingReferenceSearchCacheIT.java`
- Create: `business/src/test/java/com/jiawa/lyw/bookingreference/infrastructure/HttpBookingReferenceSearchGatewayTests.java`
- Modify: `.env.example`
- Modify: `business/src/main/resources/application.properties.example`

**Consumes:** Task 1 的网关、缓存、候选模型与错误；Task 3 的正式快照模型。

**Produces:** `LIVE`/`CACHED`/`MANUAL_REQUIRED` 的可信候选来源，不依赖真实凭据的可替身 HTTP 适配器。

- [x] **Step 1: 写签名、缓存、供应商失败的失败测试。**

```java
@Test
void rejectsTamperedOrExpiredCandidateToken() {
    String token = tokens.issue(candidateDraft, Instant.parse("2026-09-12T00:05:00Z"));
    assertThrows(BookingReferenceException.class, () -> tokens.verifySignature(token + "x"));
    var verified = tokens.verifySignature(token);
    assertThrows(BookingReferenceException.class, () ->
        tokens.requireUnexpired(verified, Instant.parse("2026-09-12T00:06:00Z")));
}

@Test
void redisReadFailureBehavesAsCacheMiss() {
    assertThat(cache.find(key)).isEmpty();
}
```

- [x] **Step 2: 运行局部测试，确认这些组件不存在。**

Run: `mvn --batch-mode --no-transfer-progress -pl business "-Dtest=com.jiawa.lyw.bookingreference.application.DefaultCandidateTokenServiceTests,com.jiawa.lyw.bookingreference.infrastructure.HttpBookingReferenceSearchGatewayTests" test`

Expected: FAIL，配置、令牌和适配器类尚不存在。

- [x] **Step 3: 定义唯一的后端配置源。**

```java
@ConfigurationProperties("app.booking-reference")
public record BookingReferenceProperties(
    URI providerBaseUrl, String providerToken, String providerSourceName,
    String candidateSigningKey, Duration connectTimeout, Duration responseTimeout,
    Duration freshTtl, Duration fallbackTtl, int maxResponseBytes, int maxResults) { }
```

在 `.env.example` 增加 `BOOKING_REFERENCE_PROVIDER_BASE_URL=https://booking-provider.example.invalid`、`BOOKING_REFERENCE_PROVIDER_TOKEN=change-me`、`BOOKING_REFERENCE_PROVIDER_SOURCE_NAME=change-me`、`BOOKING_REFERENCE_CANDIDATE_SIGNING_KEY=replace-with-at-least-32-random-bytes`、`BOOKING_REFERENCE_CONNECT_TIMEOUT=1s`、`BOOKING_REFERENCE_RESPONSE_TIMEOUT=3s`、`BOOKING_REFERENCE_MAX_RESPONSE_BYTES=262144`、`BOOKING_REFERENCE_FRESH_TTL=5m`、`BOOKING_REFERENCE_FALLBACK_TTL=30m`。`application.properties.example` 映射到同名环境变量。用 `@ConditionalOnProperty(prefix = "app.booking-reference", name = "provider-base-url")` 装配 HTTP 网关；无配置时装配显式抛出 `ProviderUnavailableException` 的网关。配置验证 `fallbackTtl >= freshTtl`、签名密钥至少 32 字节、超时与上限为正数。

- [x] **Step 4: 实现签名、Redis 缓存和 HTTP 适配器。**

候选令牌服务定义为 `String issue(CandidateDraft candidate, Instant expiresAt)` 与 `VerifiedCandidate verifySignature(String token)`；它使用 HMAC-SHA-256 签名紧凑 JSON，包含规范化候选、到期时间和版本；验证采用常数时间比较。`verifySignature` 不负责过期判断，以便 Task 5 能对同命令合法重放先比较摘要，之后再由 `requireUnexpired(VerifiedCandidate, Instant)` 限制首次写入。Redis key 为 `booking-reference:search:v1:<sha256>`，哈希输入只包含类别、规范化起终点/日期和数量；值只保存供应商无关候选与 `freshUntil`、`validUntil`。HTTP 适配器只允许向配置 base URL 的 `/v1/booking-references/search` 发送 JSON `POST`，请求字段为 `type`、`origin`、`destination`、`startDate`、`endDate` 和 `limit`，并以配置 Token 作为 Bearer 凭据。它只接受规格定义的 `items` 响应字段，来源名固定取配置值，严格限制请求/响应大小、连接/响应超时和一次重试，映射 HTTP/解析错误为 `ProviderUnavailableException`，永不记录 Token 或原始响应。

- [x] **Step 5: 运行适配器、令牌和 Redis 容器测试。**

Run: `mvn --batch-mode --no-transfer-progress -pl business "-Dtest=com.jiawa.lyw.bookingreference.application.DefaultCandidateTokenServiceTests,com.jiawa.lyw.bookingreference.infrastructure.HttpBookingReferenceSearchGatewayTests,com.jiawa.lyw.bookingreference.infrastructure.RedisBookingReferenceSearchCacheIT" test`

Expected: PASS；正确令牌可还原同一候选、篡改/过期被拒绝；缓存键没有成员或原始输入；Redis/HTTP 故障不泄漏凭据且表现为可降级失败。

- [x] **Step 6: 提交本任务。**

```bash
git add business/src/main/java/com/jiawa/lyw/config/BookingReference* \
  business/src/main/java/com/jiawa/lyw/bookingreference \
  business/src/test/java/com/jiawa/lyw/bookingreference .env.example \
  business/src/main/resources/application.properties.example
git commit -m "feat: add booking reference search resilience"
```

### Task 5: 编排确认事务并交付 HTTP 集成契约

**Files:**
- Create: `business/src/main/java/com/jiawa/lyw/bookingreference/application/DefaultBookingReferenceApplicationService.java`
- Create: `business/src/main/java/com/jiawa/lyw/bookingreference/infrastructure/BookingReferenceConfiguration.java`
- Create: `business/src/main/java/com/jiawa/lyw/bookingreference/api/BookingReferenceController.java`
- Create: `business/src/main/java/com/jiawa/lyw/bookingreference/api/BookingReferenceHttpModels.java`
- Create: `business/src/main/java/com/jiawa/lyw/bookingreference/api/BookingReferenceExceptionHandler.java`
- Create: `business/src/test/java/com/jiawa/lyw/bookingreference/application/DefaultBookingReferenceApplicationServiceTests.java`
- Create: `business/src/test/java/com/jiawa/lyw/bookingreference/api/BookingReferenceHttpIT.java`
- Modify: `scripts/run_backend_integration.py`

**Consumes:** Tasks 1–4 的领域、仓储、令牌、网关/缓存和 Task 2 的行程边界。

**Produces:** 受认证、可重放的检索、外部确认、手工确认和参考列表 API；集成运行器发现完整 #20 容器验收。

- [x] **Step 1: 写应用服务与 HTTP 验收的失败测试。**

```java
@Test
void externalConfirmationCreatesExactlyOneItemAndOneReferenceOnReplay() {
    var first = service.confirmExternal(42L, itineraryId, confirm(commandId, version, dayId, token));
    var replay = service.confirmExternal(42L, itineraryId, confirm(commandId, version, dayId, token));
    assertEquals(first.itemId(), replay.itemId());
    assertTrue(replay.replayed());
    assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM itinerary_booking_reference", Integer.class));
    assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM itinerary_item", Integer.class));
}
```

`BookingReferenceHttpIT` 使用 MySQL、Redis 与本地 HTTP 供应商替身，逐一测试 `HOTEL`、`TRAIN`、`FLIGHT` 的 `sourceName`、`sourceUpdatedAt`、`referencePrice`；命中缓存；供应商失败且无缓存的 `MANUAL_REQUIRED`；手工保存；令牌篡改；越权；版本冲突和并发同命令重试。

- [x] **Step 2: 运行失败测试。**

Run: `mvn --batch-mode --no-transfer-progress -pl business "-Dtest=com.jiawa.lyw.bookingreference.application.DefaultBookingReferenceApplicationServiceTests" test`

Expected: FAIL，编排服务与确认 API 尚不存在。

- [x] **Step 3: 实现搜索编排。**

```java
public SearchResponse search(long actor, long itineraryId, SearchQuery query) {
    arrangements.requireReferenceDay(actor, itineraryId, query.targetDayId());
    CachedSearch cached = cache.find(key(query)).orElse(null);
    if (cached != null && cached.freshUntil().isAfter(clock.instant())) return cached.response(CACHED, false);
    try { return cacheAndSign(gateway.search(query), LIVE); }
    catch (ProviderUnavailableException ignored) {
        if (cached != null && cached.validUntil().isAfter(clock.instant())) return cached.response(CACHED, true);
        return SearchResponse.manualRequired();
    }
}
```

查询结果必须签名后返回，且不把网关 DTO、错误堆栈、访问令牌或原始 JSON 暴露给 API。

- [x] **Step 4: 实现一个事务内的确认编排。**

```java
@Transactional
public ConfirmationResult confirmExternal(long actor, long itineraryId, ConfirmExternal request) {
    VerifiedCandidate verified = candidateTokens.verifySignature(request.candidateToken());
    CandidateDraft candidate = verified.candidate();
    String requestHash = hasher.hashExternal(actor, itineraryId, request.dayId(), candidate);
    var existing = repository.findByConfirmationCommand(request.commandId());
    if (existing.isPresent()) return replayIfSameActorAndHash(existing.get(), actor, requestHash);
    candidateTokens.requireUnexpired(verified, clock.instant());
    var day = arrangements.requireReferenceDay(actor, itineraryId, request.dayId());
    var item = arrangements.appendReferenceItem(actor, itineraryId, addItemEnvelope(request, candidate, day));
    repository.insert(confirmedReference(candidate, day, item.itemId(), request.commandId(), requestHash, actor));
    return ConfirmationResult.from(item, false);
}
```

手工确认走同样的事务与 `appendReferenceItem`，但只构造 `SourceKind.MANUAL`、`sourceName="手工录入"`、空外部链接的候选，并从其规范化字段计算摘要。处理唯一键竞争时重新读取同一命令，比较确认会员和摘要；只有内容一致的同命令可重放，其他冲突映射为稳定领域错误。任一失败必须让条目、命令和参考一并回滚。

- [x] **Step 5: 实现 HTTP DTO、控制器与错误映射。**

```java
@GetMapping("/itineraries/{itineraryId}/booking-references/search")
ResponseEntity<CommonResp<SearchResponse>> search(...);

@PostMapping("/itineraries/{itineraryId}/booking-references/confirm")
ResponseEntity<CommonResp<ConfirmationResponse>> confirmExternal(...);

@PostMapping("/itineraries/{itineraryId}/booking-references/manual")
ResponseEntity<CommonResp<ConfirmationResponse>> confirmManual(...);
```

控制器只取得 `CurrentMemberProvider.memberId()`、转换 DTO 和返回 `Cache-Control: no-store`。异常处理把输入/令牌错误映射 400，把访问/日程不存在映射为既有 404 语义，供应商不可用必须通过成功的 `MANUAL_REQUIRED` 搜索响应表达而非泄露上游细节。

- [x] **Step 6: 把集成测试接入完整运行器并运行它。**

在 `CONTAINER_INTEGRATION_TESTS` 增加 `com.jiawa.lyw.bookingreference.api.BookingReferenceHttpIT`。测试容器使用标签 `lyw.purpose=booking-reference-http-test` 与 `lyw.test-batch=<uuid>`，每次清空 `itinerary_booking_reference`、行程表、测试会员和 `booking-reference:*` key，类结束关闭 HTTP 替身、Redis、MySQL 并断言无残留。

Run: `python -m scripts.run_backend_integration --containers`

Expected: PASS；运行器发现 #17、#19、#20 的全部隔离 HTTP 集成测试，且不会读取宿主 DSN 或 Redis URL。

- [x] **Step 7: 提交本任务。**

```bash
git add business/src/main/java/com/jiawa/lyw/bookingreference \
  business/src/test/java/com/jiawa/lyw/bookingreference \
  scripts/run_backend_integration.py
git commit -m "feat: confirm booking references into itineraries"
```

### Task 6: 交付用户端检索、缓存提示与手工降级面板

**Files:**
- Create: `web/src/modules/itinerary-booking-reference/bookingReferenceHttp.js`
- Create: `web/src/modules/itinerary-booking-reference/bookingReferenceHttp.test.js`
- Create: `web/src/modules/itinerary-booking-reference/bookingReference.js`
- Create: `web/src/modules/itinerary-booking-reference/bookingReference.test.js`
- Create: `web/src/modules/itinerary-booking-reference/BookingReferencePanel.vue`
- Create: `web/src/modules/itinerary-booking-reference/BookingReferencePanel.test.js`
- Create: `web/src/modules/itinerary-booking-reference/bookingReference.css`
- Modify: `web/src/modules/itinerary/ItineraryEditor.vue`
- Modify: `web/src/modules/itinerary/ItineraryEditorPage.test.js`

**Consumes:** Task 5 的 HTTP paths、`LIVE`/`CACHED`/`MANUAL_REQUIRED`、候选令牌与确认响应；现有编辑器的刷新/并发禁用行为。

**Produces:** 可访问的“预订参考”面板；成功确认后只依赖重新读取的正式行程快照，不在前端手工拼接项目事实。

- [x] **Step 1: 写 HTTP 适配器和面板失败测试。**

```javascript
expect(calls).toEqual([
  { method: 'get', url: '/lyw/web/itineraries/10/booking-references/search', params: { type: 'HOTEL', destination: '杭州', startDate: '2026-09-01', dayId: '30' } },
  { method: 'post', url: '/lyw/web/itineraries/10/booking-references/confirm', data: expect.objectContaining({ candidateToken: 'signed' }) },
])
```

```javascript
expect(wrapper.text()).toContain('来源：测试供应商')
expect(wrapper.text()).toContain('缓存结果')
expect(wrapper.get('form[aria-label="手工录入预订参考"]')).toBeTruthy()
```

- [x] **Step 2: 运行前端局部测试，确认模块尚不存在。**

Run: `npm test -- --run src/modules/itinerary-booking-reference`

Expected: FAIL，文件和组件尚不存在。

- [x] **Step 3: 实现 HTTP 适配器与无秘密错误转换。**

```javascript
export const createBookingReferenceHttp = (http = request) => ({
  search: (itineraryId, params) => send('get', `${ROOT}/${itineraryId}/booking-references/search`, undefined, params),
  list: (itineraryId) => send('get', `${ROOT}/${itineraryId}/booking-references`),
  confirm: (itineraryId, command) => send('post', `${ROOT}/${itineraryId}/booking-references/confirm`, command),
  confirmManual: (itineraryId, command) => send('post', `${ROOT}/${itineraryId}/booking-references/manual`, command),
})
```

沿用 `ItineraryHttpError` 的 `status`/`errorCode` 结构；不得把供应商 HTTP 详情展示给用户。

- [x] **Step 4: 实现纯状态逻辑与面板。**

`bookingReference.js` 负责类别切换、字段合法性、候选选择和命令 UUID 生成；`BookingReferencePanel.vue` 只渲染状态并调用 API。面板要求：

```vue
<button :aria-label="`加入第 ${dayLabel} 天：${candidate.title}`" @click="confirm(candidate)">
  加入第 {{ dayLabel }} 天
</button>
<p v-if="response.status === 'CACHED'" role="status">缓存结果，更新时间：{{ formatTimestamp(candidate.sourceUpdatedAt) }}</p>
<form v-if="response.status === 'MANUAL_REQUIRED'" aria-label="手工录入预订参考" @submit.prevent="confirmManual">
```

每张卡片始终呈现来源、更新时间、参考价格/币种和安全的外部 `https` 链接。确认期间禁用本面板和编辑器写入口；确认成功触发 `confirmed`，父组件调用既有 `reload()`，不直接修改 `editor.state.snapshot`。失败可重试；版本冲突使用现有重载入口。

- [x] **Step 5: 在行程编辑器挂载面板。**

向 `ItineraryEditor.vue` 注入 `bookingReferenceHttpKey`，新增“预订参考”开关和面板。只传递当前正式行程快照、API 与 `mutationsDisabled`；不要把供应商候选写入路线、地点或 AI 规划组件状态。扩展页面测试，验证打开/关闭、确认后刷新、冲突禁用、缓存提示与手工录入均可访问。

- [x] **Step 6: 运行前端局部测试和构建。**

Run: `npm test -- --run src/modules/itinerary-booking-reference src/modules/itinerary/ItineraryEditorPage.test.js`

Run: `npm run build`

Expected: PASS；候选卡片有完整标签，未配置/无缓存时可手工保存，确认后显示后端重读的条目；生产构建不包含供应商 Token、签名密钥或示例秘密。

- [x] **Step 7: 提交本任务。**

```bash
git add web/src/modules/itinerary-booking-reference \
  web/src/modules/itinerary/ItineraryEditor.vue \
  web/src/modules/itinerary/ItineraryEditorPage.test.js
git commit -m "feat: add booking reference itinerary panel"
```

### Task 7: 收敛文档、CI 契约与完整验证

**Files:**
- Create: `docs/data/itinerary-booking-reference.md`
- Modify: `docs/data/itinerary.md`
- Modify: `tests/scripts/test_itinerary_ci_contract.py`
- Modify: `.github/workflows/ci.yml`（仅当新测试未被现有 discovery/runner 覆盖时）
- Modify: `docs/superpowers/specs/2026-09-12-itinerary-booking-reference-design.md`（将状态改为“已实现并验证”仅在全部门禁通过后）

**Consumes:** Tasks 1–6 的真实路径、表、配置、错误与测试证据。

**Produces:** 可检索的数据/安全边界文档，且 CI 明确覆盖 #20 迁移、容器集成、前端测试和供应商字段防回流。

- [x] **Step 1: 写失败的持续集成契约测试。**

```python
def test_booking_reference_has_single_data_and_boundary_contract(self):
    document = (ROOT / 'docs/data/itinerary-booking-reference.md').read_text(encoding='utf-8')
    self.assertIn('itinerary_booking_reference', document)
    self.assertIn('booking-reference:search:v1', document)
    self.assertIn('MANUAL_REQUIRED', document)
    self.assertIn('20260912_itinerary_booking_reference.sql', document)
    self.assertIn('BookingReferenceHttpIT', integration_runner)
    self.assertNotRegex(itinerary_http_models, r'provider|supplier|externalUrl|sourceUpdatedAt')
```

- [x] **Step 2: 运行该契约，确认文档/覆盖尚未完整。**

Run: `python -m unittest tests.scripts.test_itinerary_ci_contract -v`

Expected: FAIL，预订参考数据文档与 #20 覆盖断言尚不存在。

- [x] **Step 3: 编写数据链路文档。**

`docs/data/itinerary-booking-reference.md` 明确：MySQL 表是唯一确认事实；Redis key、候选令牌和 HTTP 供应商响应可丢弃；确认写入如何与行程追加同事务；缓存新鲜/有效时限；无供应商配置的手工降级；环境变量名字与秘密归属；迁移 dry-run/恢复限制；测试标签和清理规则。`docs/data/itinerary.md` 只增加一条到该文档的权威链接和表清单，不复制预订字段或供应商规则。

- [x] **Step 4: 更新 CI 契约并运行专门验证。**

Run: `python -m unittest tests.scripts.test_itinerary_booking_reference_migration tests.scripts.test_itinerary_ci_contract -v`

Run: `mvn --batch-mode --no-transfer-progress -pl business "-Dtest=com.jiawa.lyw.architecture.BookingReferenceModuleBoundaryTests" test`

Expected: PASS；Python 发现迁移和文档，架构测试拒绝跨模块内部依赖与供应商字段回流。

- [x] **Step 5: 执行完整验证与安全扫描。**

Run: `mvn --batch-mode --no-transfer-progress clean test`

Run: `python -m unittest discover -s tests -t . -v`

Run: `python -m scripts.run_backend_integration --containers`

Run: `npm test`

Run: `npm run build`

Run: `python scripts/security/scan_repository.py .`

Run: `git diff --check`

Expected: 所有受影响门禁 PASS，容器资源和 `IT-TEST-#20-BOOKING-` 数据已精确清理，安全扫描只报告类别/路径/数量且 `finding_count` 为 0，diff 无空白错误。若任何现有无关失败出现，记录其命令、最小证据和与本任务的关系，不把它计为 #20 已完成。

- [x] **Step 6: 检查完整 diff、再提交，并在已有授权下推送。**

```bash
git status --short
git diff --check
git add docs/data/itinerary-booking-reference.md docs/data/itinerary.md \
  tests/scripts/test_itinerary_ci_contract.py docs/superpowers/specs/2026-09-12-itinerary-booking-reference-design.md
git commit -m "docs: document booking reference data boundary"
git push origin codex/20260829-intelligent-travel-platform
```

推送前逐项确认没有真实供应商 Token、候选签名密钥或用户数据进入 diff；推送后只等待 PR #33 的 checks，不合并、不部署。

## Self-Review

### Spec coverage

| 规格要求 | 计划任务 |
| --- | --- |
| 酒店、火车、航班展示来源、更新时间和参考价格 | Tasks 1、4、5、6 |
| 确认后才创建普通行程安排，无订单/支付 | Tasks 2、3、5、6 |
| 有效缓存优先、无缓存手工录入 | Tasks 1、4、5、6 |
| 供应商字段不进入正式行程 API | Tasks 1、2、5、7 |
| MySQL 事实、Redis 可重建、迁移可收敛 | Tasks 3、4、7 |
| 凭据保护、权限、幂等、版本与回滚 | Tasks 2、4、5、7 |
| 前端可访问、确认后重读与构建 | Task 6 |

### Placeholder scan

已逐项核对计划：每项任务都定义输入、输出、失败测试、最小实现、验证和提交范围；没有留空的实施步骤或未定义的跨任务接口。

### Type consistency

`ReferenceType`、`SourceKind`、`SearchStatus`、`Candidate`、`ConfirmExternal`、`ConfirmManual`、`ReferenceDay`、`BookingReferenceApplicationService` 与 `ItineraryArrangementApplicationService` 的名称和字段在所有任务中保持一致。`candidateToken` 只由外部确认使用；手工确认没有它。`itemId` 和 `itineraryId` 始终为内部 `long`，在 HTTP 层才序列化为字符串。

## Execution Handoff

计划已保存到 `docs/superpowers/plans/2026-09-12-itinerary-booking-reference.md`。执行有两种方式：

1. **子代理驱动（推荐）**：每个任务使用新的子代理、两阶段审查，迭代更快。
2. **本会话执行**：在当前会话用 `superpowers:executing-plans` 按任务批次实施，并在检查点汇报。

本项目规则要求创建子代理前取得你的明确授权；选择方式 1 即表示授权仅为实现本计划的只读审查与本地代码/测试修改，仍不包含合并、部署或额外外部写入。
