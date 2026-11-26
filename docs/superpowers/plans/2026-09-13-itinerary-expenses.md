# 分类预算与共同费用分摊 Implementation Plan

> 本文记录初始开发计划。已交付的应用边界、持久化字段、数据权限与迁移口径见[行程费用数据链路](../../data/itinerary-expenses.md)。实现将更正保存为指向旧记录的关系，使用 MyBatis 注解映射，并以 HTTP 集成用例覆盖真实仓储与调用方事务回滚。

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 完成 GitHub Issue #22，让行程成员安全记录分类预计/实际费用、共同费用分摊和不涉及资金的结算建议。

**Architecture:** 新建 `itineraryexpense` 模块，让 MySQL 的费用、份额和命令表成为唯一事实源；行程模块通过最小财务访问端口统一对象级读写权限和基础币种。共同费用的分摊和净结算在应用层以确定性金额算法生成，个人费用永不进入其他成员的投影。

**Tech Stack:** Java 17、Spring Boot 3、MyBatis、MySQL 8、Vue 3、Vite、Vitest、JUnit 5、Testcontainers、Python unittest。

**Spec:** `docs/superpowers/specs/2026-09-13-itinerary-expenses-design.md`

## Global Constraints

- MySQL 是费用、分摊和幂等命令的唯一事实源；浏览器状态、汇总和结算关系均可重建。
- 金额为非负 `DECIMAL(14,2)` 语义，币种必须等于行程 `baseCurrency`；不得引入汇率或跨币种结算。
- 分类只使用 `TRANSPORT`、`LODGING`、`FOOD`、`ACTIVITY`、`SHOPPING`、`OTHER`；个人和共同范围分别使用 `PERSONAL`、`SHARED`。
- 共同费用的付款人取当前可编辑成员，参与成员取负责人或活动成员；服务端按成员 ID 稳定均分到分，绝不由浏览器上传分摊金额。
- 所有费用写入带 UUID `commandId`，更正创建替代费用而不覆盖旧费用；不实现支付、收款、退款或已结清状态。
- 模块只通过 `application` 接口跨边界，禁止跨模块 Mapper、行对象和基础设施依赖；新迁移默认 dry-run、显式 apply、可重复收敛且不写业务数据。

---

### Task 1: 固化费用领域与行程财务访问端口

**Files:**
- Create: `business/src/main/java/com/jiawa/lyw/itineraryexpense/domain/ExpenseError.java`
- Create: `business/src/main/java/com/jiawa/lyw/itineraryexpense/domain/ExpenseException.java`
- Create: `business/src/main/java/com/jiawa/lyw/itineraryexpense/domain/ExpenseModels.java`
- Create: `business/src/main/java/com/jiawa/lyw/itineraryexpense/domain/ExpenseAllocation.java`
- Create: `business/src/main/java/com/jiawa/lyw/itinerary/application/ItineraryFinancialAccessApplicationService.java`
- Modify: `business/src/main/java/com/jiawa/lyw/itinerary/application/DefaultItineraryApplicationService.java`
- Test: `business/src/test/java/com/jiawa/lyw/itineraryexpense/domain/ExpenseModelsTests.java`
- Test: `business/src/test/java/com/jiawa/lyw/itinerary/application/DefaultItineraryApplicationServiceTests.java`

**Consumes:** `ItineraryAccessPolicy`、`ItineraryModels.Snapshot`、`ItineraryStatus` 和 #21 的活动成员访问解析器。

**Produces:** `ExpenseModels.CreateExpense`、`ExpenseModels.ExpenseType`、`ExpenseModels.Visibility`、`ExpenseModels.Category`、`ExpenseAllocation.equalSplit` 与仅暴露行程状态/基础币种的 `ItineraryFinancialAccessApplicationService`。

- [ ] **Step 1: 写费用规则的失败测试。**

```java
@Test
void equalSplitDistributesRemainderByAscendingMemberId() {
    assertThat(ExpenseAllocation.equalSplit(new BigDecimal("10.00"), List.of(9L, 2L, 7L)))
            .containsExactly(
                    new ExpenseModels.Share(2L, new BigDecimal("3.34")),
                    new ExpenseModels.Share(7L, new BigDecimal("3.33")),
                    new ExpenseModels.Share(9L, new BigDecimal("3.33"))
            );
}

@Test
void personalExpenseRejectsParticipantsAndForeignCurrency() {
    assertThrows(ExpenseException.class, () -> personalWithParticipants());
    assertThrows(ExpenseException.class, () -> requestWithCurrency("USD", "CNY"));
}
```

再增加 `DefaultItineraryApplicationServiceTests`，证明负责人和活动 `EDITOR` 可取得 `requireEditable` 财务上下文，`READER` 只能取得 `requireReadable`，无访问关系仍表现为 `NOT_FOUND`。

- [ ] **Step 2: 运行领域失败测试。**

Run: `mvn --batch-mode --no-transfer-progress -pl business "-Dtest=com.jiawa.lyw.itineraryexpense.domain.ExpenseModelsTests,com.jiawa.lyw.itinerary.application.DefaultItineraryApplicationServiceTests" test`

Expected: FAIL，因为费用领域模型和财务访问端口尚不存在。

- [ ] **Step 3: 实现不变量和最小跨模块端口。**

```java
public interface ItineraryFinancialAccessApplicationService {
    record FinancialContext(long itineraryId, ItineraryStatus status, Currency baseCurrency) { }
    FinancialContext requireReadable(long actorMemberId, long itineraryId);
    FinancialContext requireEditable(long actorMemberId, long itineraryId);
}
```

让 `DefaultItineraryApplicationService` 实现该接口并复用 `get`/`lockForEdit` 与 `ItineraryAccessPolicy`，不得让费用模块访问 `ItineraryRepository`。`ExpenseModels` 要在构造时验证 UUID、长度、两位金额、基础币种、类别、行程状态以及个人/共同形状；`ExpenseAllocation.equalSplit` 先把金额转为分，再按成员 ID 生成不可变 `Share` 列表并断言总额守恒。

- [ ] **Step 4: 运行领域和行程端口测试。**

Run: `mvn --batch-mode --no-transfer-progress -pl business "-Dtest=com.jiawa.lyw.itineraryexpense.domain.ExpenseModelsTests,com.jiawa.lyw.itinerary.application.DefaultItineraryApplicationServiceTests" test`

Expected: PASS；所有边界输入、读写角色和到分分摊均有确定结论。

### Task 2: 交付可收敛的费用事实表和 MyBatis 仓储

**Files:**
- Create: `sql/migrations/20260913_itinerary_expenses.sql`
- Modify: `sql/travel_share.sql`
- Create: `business/src/main/java/com/jiawa/lyw/itineraryexpense/application/ExpenseRepository.java`
- Create: `business/src/main/java/com/jiawa/lyw/itineraryexpense/infrastructure/ExpenseMapper.java`
- Create: `business/src/main/java/com/jiawa/lyw/itineraryexpense/infrastructure/ExpenseRows.java`
- Create: `business/src/main/java/com/jiawa/lyw/itineraryexpense/infrastructure/MyBatisExpenseRepository.java`
- Create: `business/src/main/resources/mapper/itineraryexpense/ExpenseMapper.xml`
- Test: `tests/scripts/test_itinerary_expenses_migration.py`
- Test: `business/src/test/java/com/jiawa/lyw/itineraryexpense/infrastructure/ExpenseRepositoryIT.java`

**Consumes:** Task 1 的枚举和验证规则、行程/会员/协作表的稳定外键事实。

**Produces:** 费用、共同费用份额和费用命令的可重复 MySQL 契约，及不泄露 MyBatis 行对象的 `ExpenseRepository`。

- [ ] **Step 1: 写迁移和仓储失败测试。**

```python
def test_apply_converges_three_expense_tables_and_rejects_nonempty_drift(self):
    first = run_sql_script(mysql, schema, MIGRATION_PATH, ITINERARY_EXPENSES_MIGRATION, apply=True)
    second = run_sql_script(mysql, schema, MIGRATION_PATH, ITINERARY_EXPENSES_MIGRATION, apply=True)
    self.assertIn("missing_table_count\t0", first)
    self.assertIn("missing_table_count\t0", second)
```

```java
@Test
void activeExpenseRoundTripsSharesAndCorrectionChain() {
    repository.insert(createdSharedExpense());
    assertThat(repository.findVisibleByItinerary(10L)).singleElement()
            .satisfies(expense -> assertThat(expense.shares()).hasSize(3));
}
```

- [ ] **Step 2: 运行失败测试。**

Run: `python -m unittest tests.scripts.test_itinerary_expenses_migration -v`

Run: `mvn --batch-mode --no-transfer-progress -pl business "-Dtest=com.jiawa.lyw.itineraryexpense.infrastructure.ExpenseRepositoryIT" test`

Expected: FAIL，因为迁移、Mapper 和仓储尚不存在。

- [ ] **Step 3: 实现三表、迁移验证和仓储。**

`itinerary_expense` 保存 `id`、`itinerary_id`、`corrected_by_expense_id`、`expense_type`、`category`、`visibility`、`description`、`amount`、`currency`、`paid_by_member_id`、`created_by_member_id`、`created_at`；`itinerary_expense_share` 保存 `expense_id`、`member_id`、`share_amount`；`itinerary_expense_command` 保存命令 UUID、成员、行程、操作、请求摘要、结果费用 ID 和完成时间。添加外键、唯一索引和 CHECK，限制枚举、金额、币种和 SHA-256 摘要；迁移用既有元数据表/过程模式检查列、索引、外键、CHECK 和旧规则残留，在非空漂移表上失败。

仓储提供 `findByCommand`、`findActiveByIdForUpdate`、`findVisibleActive`、`findCorrectionChain`、`insertExpenseWithShares`、`markCorrected` 和 `completeCommand`。查询共同费用时加载份额；个人费用按 `paid_by_member_id = actor` 过滤，不能把过滤留给 Controller。

- [ ] **Step 4: 运行迁移和仓储测试。**

Run: `python -m unittest tests.scripts.test_itinerary_expenses_migration -v`

Run: `mvn --batch-mode --no-transfer-progress -pl business "-Dtest=com.jiawa.lyw.itineraryexpense.infrastructure.ExpenseRepositoryIT" test`

Expected: PASS；空库/基线一致，迁移重复无副作用，数据和历史链均可从仓储重建。

### Task 3: 编排费用命令、结算投影和 HTTP 契约

**Files:**
- Create: `business/src/main/java/com/jiawa/lyw/itineraryexpense/application/ItineraryExpenseApplicationService.java`
- Create: `business/src/main/java/com/jiawa/lyw/itineraryexpense/application/DefaultItineraryExpenseApplicationService.java`
- Create: `business/src/main/java/com/jiawa/lyw/itineraryexpense/application/ExpenseCommandHasher.java`
- Create: `business/src/main/java/com/jiawa/lyw/itineraryexpense/infrastructure/ItineraryExpenseConfiguration.java`
- Create: `business/src/main/java/com/jiawa/lyw/itineraryexpense/api/ItineraryExpenseController.java`
- Create: `business/src/main/java/com/jiawa/lyw/itineraryexpense/api/ItineraryExpenseHttpModels.java`
- Create: `business/src/main/java/com/jiawa/lyw/itineraryexpense/api/ItineraryExpenseExceptionHandler.java`
- Create: `business/src/test/java/com/jiawa/lyw/itineraryexpense/application/DefaultItineraryExpenseApplicationServiceTests.java`
- Create: `business/src/test/java/com/jiawa/lyw/itineraryexpense/api/ItineraryExpenseHttpIT.java`
- Modify: `scripts/run_backend_integration.py`

**Consumes:** Tasks 1–2 的访问端口、规则、仓储和迁移。

**Produces:** 可认证、可重放、事务性费用 API 和从当前共同费用重建的结算建议。

- [ ] **Step 1: 写应用和 HTTP 失败测试。**

```java
@Test
void sharedExpenseCreatesExactSharesAndStableSettlementWithoutPersonalLeakage() {
    service.create(editor, itineraryId, shared(commandId, "10.00", List.of(owner, reader, editor)));
    var overview = service.overview(reader, itineraryId);
    assertThat(overview.sharedExpenses()).singleElement();
    assertThat(overview.personalExpenses()).isEmpty();
    assertThat(overview.settlements()).containsExactly(new Settlement(reader, editor, new BigDecimal("3.34")));
}
```

`ItineraryExpenseHttpIT` 使用真实 MySQL 和 #21 的协作成员，覆盖个人费用只对本人可见、只读成员无法写入、参与成员必须活动、同命令重放、不同内容的命令冲突、更正链、回滚和不出现支付路由。

- [ ] **Step 2: 运行失败测试。**

Run: `mvn --batch-mode --no-transfer-progress -pl business "-Dtest=com.jiawa.lyw.itineraryexpense.application.DefaultItineraryExpenseApplicationServiceTests,com.jiawa.lyw.itineraryexpense.api.ItineraryExpenseHttpIT" test`

Expected: FAIL，因为费用应用服务、控制器和 Spring 配置尚不存在。

- [ ] **Step 3: 实现事务编排和结算算法。**

```java
@Transactional(isolation = Isolation.READ_COMMITTED)
public ExpenseView create(long actor, long itineraryId, CreateExpense command) {
    var context = financialAccess.requireEditable(actor, itineraryId);
    var replay = repository.findByCommand(command.commandId());
    if (replay.isPresent()) return replayIfSameActorAndHash(replay.get(), actor, itineraryId, command);
    var expense = ExpenseModels.newExpense(ids.nextId(), actor, context, command, clock.instant());
    repository.reserveCommand(command.commandId(), actor, itineraryId, "CREATE", hasher.hash(command));
    repository.insertExpenseWithShares(expense);
    repository.completeCommand(command.commandId(), expense.id());
    return ExpenseView.from(expense, false);
}
```

`correct` 锁定当前费用，验证 actor 是原垫付成员、原费用尚未被更正，并在同一事务内写新费用/份额、设置 `corrected_by_expense_id` 和完成命令。`overview` 先经财务读取端口验证，再由仓储获取当前可见费用；只对共同费用计算“垫付减份额”净额并以升序双指针生成结算建议。整个模块不存储“已付款”或净额投影。

- [ ] **Step 4: 实现 HTTP 层与稳定错误响应。**

```java
@GetMapping("/itineraries/{itineraryId}/expenses")
ResponseEntity<CommonResp<OverviewResponse>> overview(@PathVariable long itineraryId);

@PostMapping("/itineraries/{itineraryId}/expenses")
ResponseEntity<CommonResp<ExpenseResponse>> create(@PathVariable long itineraryId, @RequestBody CreateExpenseRequest request);

@PostMapping("/itineraries/{itineraryId}/expenses/{expenseId}/corrections")
ResponseEntity<CommonResp<ExpenseResponse>> correct(...);
```

所有响应 ID 以字符串序列化，响应头为 `Cache-Control: no-store`。控制器只取得 `CurrentMemberProvider.memberId()` 并转换 DTO；异常处理将访问与个人费用越权统一映射为既有 404 语义，把输入/参与成员/币种/状态错误映射为 400，把命令冲突映射为 409，绝不回显成员邮箱、个人费用或 SQL 细节。

- [ ] **Step 5: 将容器 HTTP 集成测试接入运行器并运行。**

在 `CONTAINER_INTEGRATION_TESTS` 中加入 `com.jiawa.lyw.itineraryexpense.api.ItineraryExpenseHttpIT`。测试使用 `lyw.purpose=itinerary-expense-http-test` 与 `lyw.test-batch=<uuid>` 标识，类结束精确清空三张费用表、协作表、行程表和 `IT-TEST-#22-` 会员。

Run: `python -m scripts.run_backend_integration --containers`

Expected: PASS；费用事务在隔离 MySQL 中通过，容器和测试数据无残留。

### Task 4: 交付预算与费用用户端面板

**Files:**
- Create: `web/src/modules/itinerary-expense/itineraryExpenseHttp.js`
- Create: `web/src/modules/itinerary-expense/itineraryExpenseHttp.test.js`
- Create: `web/src/modules/itinerary-expense/itineraryExpense.js`
- Create: `web/src/modules/itinerary-expense/itineraryExpense.test.js`
- Create: `web/src/modules/itinerary-expense/ItineraryExpensePanel.vue`
- Create: `web/src/modules/itinerary-expense/ItineraryExpensePanel.test.js`
- Create: `web/src/modules/itinerary-expense/itineraryExpense.css`
- Modify: `web/src/modules/itinerary/ItineraryEditor.vue`
- Modify: `web/src/modules/itinerary/ItineraryEditorPage.test.js`

**Consumes:** Task 3 的四个 HTTP 路由、费用总览、服务端分摊和结算响应。

**Produces:** 可访问的费用面板；成功写入后只依赖后端重读投影，浏览器不执行金额分摊或资金行为。

- [ ] **Step 1: 写 HTTP 适配器和面板失败测试。**

```javascript
expect(calls).toContainEqual({
  method: 'post',
  url: '/lyw/web/itineraries/10/expenses',
  data: expect.objectContaining({ visibility: 'SHARED', participantMemberIds: ['2', '7'] }),
})
expect(wrapper.get('form[aria-label="新增行程费用"]')).toBeTruthy()
expect(wrapper.text()).toContain('仅计算结算建议，不会发起付款')
```

测试还应断言只读成员没有提交按钮、个人费用不显示给其他成员、更正成功会再次请求总览、服务端份额/结算金额准确显示。

- [ ] **Step 2: 运行前端失败测试。**

Run: `npm test -- --run src/modules/itinerary-expense src/modules/itinerary/ItineraryEditorPage.test.js`

Expected: FAIL，因为费用 HTTP 模块和面板尚不存在。

- [ ] **Step 3: 实现 HTTP 适配器、状态逻辑和面板。**

`itineraryExpenseHttp.js` 只封装总览、创建、更正和历史端点，并沿用 `ItineraryHttpError` 的安全错误形状；`itineraryExpense.js` 负责表单必填、UUID 生成和请求中禁用状态，但不得计算分摊或结算。`ItineraryExpensePanel.vue` 渲染服务端返回的类别汇总、费用、份额和结算建议；共同费用仅让用户选择当前成员，不接收份额输入；实际费用可用性按服务端状态响应控制。

```vue
<p class="itinerary-expense__notice" role="note">仅计算结算建议，不会发起付款。</p>
<fieldset v-if="draft.visibility === 'SHARED'" aria-label="共同费用参与成员">
  <label v-for="member in members" :key="member.memberId">
    <input v-model="draft.participantMemberIds" type="checkbox" :value="member.memberId">{{ member.displayName }}
  </label>
</fieldset>
```

创建、更正成功发出 `changed`，父编辑器调用费用总览重载，而不是把本地结果合并进缓存快照。错误状态保留输入供同一 `commandId` 重试；所有金额和状态同时有文字、颜色和可读标签。

- [ ] **Step 4: 在行程编辑器挂载并验证。**

在 `ItineraryEditor.vue` 注入费用 HTTP 客户端和现有协作成员投影，增加“预算与费用”开关及响应式布局类。只把行程 ID、当前成员角色、费用总览与写入禁用状态传入面板；不要把个人费用传给协作、地图、预订或 AI 组件。

Run: `npm test -- --run src/modules/itinerary-expense src/modules/itinerary/ItineraryEditorPage.test.js`

Run: `npm run build`

Expected: PASS；窄屏仍为单列，个人隐私、服务端分摊、只读禁用和无付款文案均可验证。

### Task 5: 收敛数据文档、架构契约并完成验证

**Files:**
- Create: `docs/data/itinerary-expenses.md`
- Modify: `docs/data/itinerary.md`
- Modify: `tests/scripts/migration_specs.py`
- Modify: `tests/scripts/test_itinerary_ci_contract.py`
- Create: `business/src/test/java/com/jiawa/lyw/architecture/ItineraryExpenseModuleBoundaryTests.java`
- Modify: `docs/superpowers/specs/2026-09-13-itinerary-expenses-design.md`
- Modify: `docs/superpowers/plans/2026-09-13-itinerary-expenses.md`

**Consumes:** Tasks 1–4 的真实表、端口、路由和测试类。

**Produces:** 单一数据口径、反跨模块依赖回归测试和 #22 的完整可重复验证证据。

- [ ] **Step 1: 写 CI 契约和架构边界失败测试。**

```python
def test_expense_data_and_ci_contract(self):
    document = (ROOT / 'docs/data/itinerary-expenses.md').read_text(encoding='utf-8')
    self.assertIn('itinerary_expense_share', document)
    self.assertIn('ItineraryFinancialAccessApplicationService', document)
    self.assertIn('ItineraryExpenseHttpIT', integration_runner)
    self.assertNotRegex(document, r'支付|转账.*接口')
```

```java
@Test
void expenseModuleDoesNotDependOnForeignInfrastructure() {
    noClasses().that().resideInAPackage("..itineraryexpense..").should()
            .dependOnClassesThat().resideInAnyPackage("..itinerary.infrastructure..", "..itinerarycollaboration.infrastructure..");
}
```

- [ ] **Step 2: 运行失败测试。**

Run: `python -m unittest tests.scripts.test_itinerary_ci_contract -v`

Run: `mvn --batch-mode --no-transfer-progress -pl business "-Dtest=com.jiawa.lyw.architecture.ItineraryExpenseModuleBoundaryTests" test`

Expected: FAIL，因为费用数据文档和模块边界规则尚不存在。

- [ ] **Step 3: 编写事实源文档并接入迁移/CI 契约。**

`docs/data/itinerary-expenses.md` 只记录三张 MySQL 表、活动费用/更正链、共同份额、个人隐私过滤、确定性结算、命令幂等、迁移/恢复限制和 #23/#24 扩展边界。`docs/data/itinerary.md` 只增加该文档的权威链接，不能复制费用字段。将 `20260913_itinerary_expenses.sql` 注册到 `migration_specs.py`，使 CI 契约明确检查迁移、容器 HTTP 测试和前端模块。

- [ ] **Step 4: 运行受影响门禁。**

Run: `python -m unittest tests.scripts.test_itinerary_expenses_migration tests.scripts.test_itinerary_ci_contract -v`

Run: `mvn --batch-mode --no-transfer-progress -pl business "-Dtest=com.jiawa.lyw.architecture.ItineraryExpenseModuleBoundaryTests" test`

Run: `python -m scripts.run_backend_integration --containers`

Expected: PASS；迁移可重复、架构边界固定、容器验收已纳入运行器。

- [ ] **Step 5: 执行完整验证与安全扫描。**

Run: `mvn --batch-mode --no-transfer-progress clean test`

Run: `python -m unittest discover -s tests -t . -v`

Run: `npm test`

Run: `npm run build`

Run: `python scripts/security/scan_repository.py .`

Run: `git diff --check`

Expected: 所有受影响门禁 PASS，`finding_count` 为 0，容器与 `IT-TEST-#22-` 数据精确清理，diff 无空白错误。若出现既有无关失败，记录最小证据且不将其计为交付完成。

## Self-Review

### Spec coverage

| Issue #22 验收项 | 计划任务 |
| --- | --- |
| 类别、预计/实际、币种、范围、付款成员 | Tasks 1–4 |
| 个人仅本人、共同仅相关成员可见 | Tasks 1、2、3、4 |
| 参与成员、确定份额与净结算 | Tasks 1、2、3、4 |
| 不提供真实资金能力且修改可追溯 | Tasks 1、2、3、4、5 |

### Placeholder scan

已逐项确认：任务含有明确文件、跨模块接口、失败测试、实现规则与验证命令；没有留待后续决定的实现占位。

### Type consistency

`ItineraryFinancialAccessApplicationService.FinancialContext` 在费用领域、应用服务和 Spring 配置中使用相同的行程 ID、状态和 `Currency`；`ExpenseModels.Share` 始终以内部 `long memberId` 和 `BigDecimal` 表示，在 HTTP 边界才转为字符串 ID。`commandId` 仅为 UUID，费用和更正均通过相同的请求摘要与重放规则处理。
