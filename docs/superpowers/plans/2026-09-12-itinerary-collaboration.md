# 行程成员协作 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 交付可接受邀请的行程成员协作、唯一负责人、站内协作通知与后端统一对象级权限。

**Architecture:** `itinerary` 保持行程、负责人、版本和命令的唯一事实源；它通过扩展后的 `ItineraryAccessPolicy` 与最小 `ItineraryMemberAccessResolver` 端口授权已接受成员。新的 `itinerarycollaboration` 深模块拥有非负责人关系、邀请、变更记录、协作命令和站内通知，并只使用行程与身份模块的正式应用接口。

**Tech Stack:** Java 17、Spring Boot 3、MyBatis、MySQL 8、Vue 3、Vite、Vitest、JUnit 5、ArchUnit、Testcontainers。

**Spec:** `docs/superpowers/specs/2026-09-12-itinerary-collaboration-design.md`

## Global Constraints

- MySQL 是正式业务数据事实源；不得把协作角色、邀请或通知放入 Redis、前端状态或 `itinerary` JSON 副本。
- 负责人只以 `itinerary.owner_member_id` 为正式事实源；成员表不得存储 `OWNER` 角色。
- 只读成员可读不可写；可编辑成员只获得普通行程编辑与预订参考确认权限；AI 建议确认仍是负责人专属。
- 所有协作写命令含 UUID `commandId`，以会员、操作和 SHA-256 请求摘要收敛重试。
- 迁移默认 dry-run，只有显式 apply 才修改数据库；空库基线与增量迁移必须一致。
- 不使用短信、邮件验证码、邀请链接、通用聊天或外部消息投递；所有通知为站内持久化消息。
- 跨模块只能依赖正式 `application` 接口；不得导入其他模块的 `infrastructure`、Mapper、行对象或 SQL。
- 测试只使用隔离 Testcontainers 数据库与可清理 `IT-TEST-#21-<batch>` 数据；不得连接生产环境。

---

### Task 1: 扩展行程授权接缝并保持负责人兼容语义（已完成）

**Files:**
- Create: `business/src/main/java/com/jiawa/lyw/itinerary/application/ItineraryMemberAccessResolver.java`
- Create: `business/src/main/java/com/jiawa/lyw/itinerary/application/CollaborativeItineraryAccessPolicy.java`
- Modify: `business/src/main/java/com/jiawa/lyw/itinerary/application/ItineraryAccessPolicy.java`
- Modify: `business/src/main/java/com/jiawa/lyw/itinerary/application/OwnerOnlyItineraryAccessPolicy.java`
- Modify: `business/src/main/java/com/jiawa/lyw/itinerary/application/DefaultItineraryApplicationService.java`
- Test: `business/src/test/java/com/jiawa/lyw/itinerary/application/CollaborativeItineraryAccessPolicyTests.java`

**Interfaces:**
- Consumes: 既有 `ItineraryError.ITINERARY_NOT_FOUND` 的不泄露资源归属语义。
- Produces: `ItineraryMemberAccessResolver.Access`、`ItineraryAccessPolicy.assertCanRead(actor, itineraryId, owner)` 与 `assertCanEdit(actor, itineraryId, owner)`。

- [x] **Step 1: 写失败的策略测试。**

    @Test
    void readerMayReadButCannotEditAndEditorMayDoBoth() {
        ItineraryMemberAccessResolver resolver = (itineraryId, memberId) ->
            memberId == 7 ? Access.READER : memberId == 8 ? Access.EDITOR : Access.NONE;
        ItineraryAccessPolicy policy = new CollaborativeItineraryAccessPolicy(resolver);
        policy.assertCanRead(7, 100L, 42L);
        assertNotFound(() -> policy.assertCanEdit(7, 100L, 42L));
        policy.assertCanEdit(8, 100L, 42L);
        policy.assertCanEdit(42, 100L, 42L);
    }

- [x] **Step 2: 运行测试确认失败。**

Run: `mvn --batch-mode --no-transfer-progress -pl business "-Dtest=CollaborativeItineraryAccessPolicyTests" test`

Expected: FAIL，协作访问策略与 resolver 类型尚不存在。

- [x] **Step 3: 实现最小端口与策略。**

    public interface ItineraryMemberAccessResolver {
        enum Access { NONE, READER, EDITOR }
        Access findActiveAccess(long itineraryId, long memberId);
    }

`CollaborativeItineraryAccessPolicy` 先允许负责人，读操作允许 `READER` 或 `EDITOR`，写操作只允许 `EDITOR`；其余情况抛现有不存在错误。`OwnerOnlyItineraryAccessPolicy` 忽略 itineraryId 并保持旧行为。所有核心读取、锁定写入和参考日读取都传真实 itineraryId；Controller 不增加角色判断。

- [x] **Step 4: 运行聚焦测试。**

Run: `mvn --batch-mode --no-transfer-progress -pl business "-Dtest=CollaborativeItineraryAccessPolicyTests,ItineraryCommandContractTests,DefaultItineraryApplicationServiceTests" test`

Expected: PASS；负责人兼容、阅读者不可写、编辑者可写且未激活成员表现为不存在。

- [x] **Step 5: 提交授权接缝。**

    git add business/src/main/java/com/jiawa/lyw/itinerary/application business/src/test/java/com/jiawa/lyw/itinerary/application
    git commit -m "feat: add collaborative itinerary access seam"

### Task 2: 暴露受控会员目录与行程负责人正式接口（已完成）

**Files:**
- Create: `business/src/main/java/com/jiawa/lyw/identity/application/MemberDirectoryApplicationService.java`
- Modify: `business/src/main/java/com/jiawa/lyw/identity/application/DefaultIdentityApplicationService.java`
- Modify: `business/src/main/java/com/jiawa/lyw/identity/infrastructure/IdentityMapper.java`
- Create: `business/src/main/java/com/jiawa/lyw/itinerary/application/ItineraryOwnershipApplicationService.java`
- Modify: `business/src/main/java/com/jiawa/lyw/itinerary/application/ItineraryRepository.java`
- Modify: `business/src/main/java/com/jiawa/lyw/itinerary/infrastructure/ItineraryMapper.java`
- Modify: `business/src/main/java/com/jiawa/lyw/itinerary/infrastructure/MyBatisItineraryRepository.java`
- Modify: `business/src/main/java/com/jiawa/lyw/itinerary/application/DefaultItineraryApplicationService.java`
- Test: `business/src/test/java/com/jiawa/lyw/identity/application/DefaultIdentityApplicationServiceTests.java`
- Test: `business/src/test/java/com/jiawa/lyw/itinerary/application/DefaultItineraryApplicationServiceTests.java`

**Interfaces:**
- Consumes: 已验证账号状态、核心行程 owner_member_id、行程乐观版本。
- Produces: `MemberDirectoryApplicationService.findVerifiedByEmail(email)` 和 `ItineraryOwnershipApplicationService.transfer(actor, itineraryId, expectedVersion, newOwnerMemberId)`。

- [x] **Step 1: 写失败的目录与转让测试。**

    assertThat(directory.findVerifiedByEmail(email))
        .contains(new MemberDirectoryApplicationService.MemberEntry(88L, displayName));
    assertThat(directory.findVerifiedByEmail(unverifiedEmail)).isEmpty();
    assertThat(ownership.transfer(42L, 100L, 3L, 88L).version()).isEqualTo(4L);

- [x] **Step 2: 运行测试确认失败。**

Run: `mvn --batch-mode --no-transfer-progress -pl business "-Dtest=DefaultIdentityApplicationServiceTests,DefaultItineraryApplicationServiceTests" test`

Expected: FAIL，目录与转让接口尚未定义。

- [x] **Step 3: 实现最小、无凭据泄露的正式接口。**

    public interface MemberDirectoryApplicationService {
        record MemberEntry(long memberId, String displayName) { }
        Optional<MemberEntry> findVerifiedByEmail(String normalizedEmail);
    }

    public interface ItineraryOwnershipApplicationService {
        record Ownership(long itineraryId, long ownerMemberId, long version, String title) { }
        Ownership requireOwnership(long actorMemberId, long itineraryId);
        Ownership transfer(long actorMemberId, long itineraryId, long expectedVersion, long newOwnerMemberId);
    }

身份 Mapper 只返回会员 ID 与昵称，并过滤未验证或不可用账号；永不返回密码、令牌、手机或邮箱。行程仓储新增 `updateOwnerMemberId(itineraryId, expectedVersion, newOwnerMemberId, nextVersion, now)`；默认服务在锁定快照、验证负责人后调用它，受影响行数不是 1 时复用现有版本冲突错误。

- [x] **Step 4: 运行测试。**

Run: `mvn --batch-mode --no-transfer-progress -pl business "-Dtest=DefaultIdentityApplicationServiceTests,DefaultItineraryApplicationServiceTests,IdentityModuleBoundaryTests,ItineraryModuleBoundaryTests" test`

Expected: PASS；目录不暴露凭据，只有负责人可转让，版本冲突不更新负责人。

- [x] **Step 5: 提交正式跨模块接口。**

    git add business/src/main/java/com/jiawa/lyw/identity business/src/main/java/com/jiawa/lyw/itinerary business/src/test/java/com/jiawa/lyw
    git commit -m "feat: expose itinerary collaboration application ports"

### Task 3: 建立协作领域、迁移和持久化仓储（已完成）

**Files:**
- Create: `business/src/main/java/com/jiawa/lyw/itinerarycollaboration/domain/CollaborationModels.java`
- Create: `business/src/main/java/com/jiawa/lyw/itinerarycollaboration/domain/CollaborationError.java`
- Create: `business/src/main/java/com/jiawa/lyw/itinerarycollaboration/domain/CollaborationException.java`
- Create: `business/src/main/java/com/jiawa/lyw/itinerarycollaboration/application/CollaborationRepository.java`
- Create: `business/src/main/java/com/jiawa/lyw/itinerarycollaboration/infrastructure/CollaborationMapper.java`
- Create: `business/src/main/java/com/jiawa/lyw/itinerarycollaboration/infrastructure/CollaborationRows.java`
- Create: `business/src/main/java/com/jiawa/lyw/itinerarycollaboration/infrastructure/MyBatisCollaborationRepository.java`
- Create: `sql/migrations/20260912_itinerary_collaboration.sql`
- Modify: `sql/travel_share.sql`
- Create: `tests/scripts/test_itinerary_collaboration_migration.py`
- Test: `business/src/test/java/com/jiawa/lyw/itinerarycollaboration/infrastructure/CollaborationRepositoryIT.java`

**Interfaces:**
- Consumes: Task 1 Access，Task 2 会员与负责人 ID。
- Produces: 关系状态、关系锁、命令预留/重放、变更和通知的事务仓储操作。

- [x] **Step 1: 写失败的关系状态和迁移约束测试。**

    assertThat(MemberState.INVITED.accept()).isEqualTo(MemberState.ACTIVE);
    assertThatThrownBy(() -> MemberState.REMOVED.accept())
        .isInstanceOf(CollaborationException.class);

Python 测试在空库应用基线与两次迁移后断言四张表存在、角色检查只含 EDITOR/READER、关系状态检查只含五种状态、负责人字段未复制到协作表、重复 apply 的缺失项为零。

- [x] **Step 2: 确认测试失败。**

Run: `python -m unittest tests.scripts.test_itinerary_collaboration_migration -v`

Expected: FAIL，迁移与领域类型尚不存在。

- [x] **Step 3: 实现规范化表与仓储。**

`itinerary_collaboration_member` 包含 id、itinerary_id、member_id、role、state、invited_by_member_id、invited_at、accepted_at、updated_at 以及唯一键 `(itinerary_id, member_id)`；禁止 owner_member_id 与 OWNER。`itinerary_member_change` 记录变更类型、操作者、目标会员、可选旧/新角色和发生时间；命令表使用全局唯一 command_id、操作者、操作、摘要和结果关系 ID；通知表记录收件人、变更 ID、行程 ID、通知类型、已读时间和创建时间。所有外键、索引与枚举检查按规格定义；关系锁查询使用 `FOR UPDATE`。

- [x] **Step 4: 运行仓储和迁移测试。**

Run: `python -m unittest tests.scripts.test_itinerary_collaboration_migration -v; mvn --batch-mode --no-transfer-progress -pl business -Pintegration -Dit.test=CollaborationRepositoryIT verify`

Expected: PASS；迁移可收敛，关系锁、命令唯一键、变更和通知可持久化。

- [x] **Step 5: 提交领域与持久化边界。**

    git add sql/travel_share.sql sql/migrations/20260912_itinerary_collaboration.sql tests/scripts/test_itinerary_collaboration_migration.py business/src/main/java/com/jiawa/lyw/itinerarycollaboration business/src/test/java/com/jiawa/lyw/itinerarycollaboration
    git commit -m "feat: persist itinerary collaboration facts"

### Task 4: 实现协作用例、原子负责人转让与权限解析器（实现与验证完成，待提交）

**Files:**
- Create: `business/src/main/java/com/jiawa/lyw/itinerarycollaboration/application/ItineraryCollaborationApplicationService.java`
- Create: `business/src/main/java/com/jiawa/lyw/itinerarycollaboration/application/DefaultItineraryCollaborationApplicationService.java`
- Create: `business/src/main/java/com/jiawa/lyw/itinerarycollaboration/application/CollaborationCommandHasher.java`
- Create: `business/src/main/java/com/jiawa/lyw/itinerarycollaboration/application/RepositoryBackedItineraryMemberAccessResolver.java`
- Create: `business/src/main/java/com/jiawa/lyw/itinerarycollaboration/infrastructure/ItineraryCollaborationConfiguration.java`
- Test: `business/src/test/java/com/jiawa/lyw/itinerarycollaboration/application/DefaultItineraryCollaborationApplicationServiceTests.java`
- Modify: `business/src/main/java/com/jiawa/lyw/itinerary/infrastructure/ItineraryConfiguration.java`

**Interfaces:**
- Consumes: Task 1 resolver/policy、Task 2 directory/ownership、Task 3 repository。
- Produces: 邀请、接受、拒绝、角色调整、移除、转让、成员投影和通知读取的正式协作服务。

- [x] **Step 1: 写领域用例失败测试。**

    var invited = service.invite(42L, 100L, new InviteCommand(commandId, email, Role.EDITOR));
    assertThat(invited.state()).isEqualTo(MemberState.INVITED);
    service.accept(88L, invited.invitationId(), new AcceptCommand(acceptId));
    assertThat(resolver.findActiveAccess(100L, 88L)).isEqualTo(Access.EDITOR);

同一测试类还必须覆盖未知/未验证账号、拒绝与移除立即失效、只读成员不被解析为编辑者、同命令才重放、转让后新负责人唯一且旧负责人成为编辑者，以及通知或变更写入失败时全部回滚。

- [x] **Step 2: 运行测试确认失败。**

Run: `mvn --batch-mode --no-transfer-progress -pl business "-Dtest=DefaultItineraryCollaborationApplicationServiceTests" test`

Expected: FAIL，协作应用服务尚不存在。

- [x] **Step 3: 实现事务用例。**

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TransferView transferOwnership(long actor, long itineraryId, TransferCommand command) {
        Ownership before = ownership.requireOwnership(actor, itineraryId);
        MemberRecord target = repository.lockMember(itineraryId, command.memberId())
            .orElseThrow(() -> new CollaborationException(CollaborationError.TRANSFER_TARGET_NOT_ACTIVE));
        requireActive(target);
        Ownership after = ownership.transfer(actor, itineraryId, command.expectedVersion(), target.memberId());
        repository.activateEditor(itineraryId, actor, clock.instant());
        repository.removeForNewOwner(target.id(), clock.instant());
        long changeId = repository.appendOwnershipTransferredChange(itineraryId, actor, target.memberId(), clock.instant());
        repository.insertOwnershipTransferNotifications(changeId, actor, target.memberId(), clock.instant());
        return new TransferView(after.ownerMemberId(), after.version());
    }

所有写用例先预留协作命令，再锁定关系与检查状态，最后同事务写关系、变更和通知并完成命令。哈希只包含规范化命令载荷。配置将 `RepositoryBackedItineraryMemberAccessResolver` 注入 `CollaborativeItineraryAccessPolicy`，替换运行时 OwnerOnly 策略。

- [x] **Step 4: 运行应用与架构测试。**

Run: `mvn --batch-mode --no-transfer-progress -pl business "-Dtest=DefaultItineraryCollaborationApplicationServiceTests,CollaborativeItineraryAccessPolicyTests,ItineraryModuleBoundaryTests" test`

Expected: PASS；关系状态转换、幂等、转让和授权语义受测试覆盖。

- [ ] **Step 5: 提交协作事务。**

    git add business/src/main/java/com/jiawa/lyw/itinerarycollaboration business/src/main/java/com/jiawa/lyw/itinerary/infrastructure/ItineraryConfiguration.java business/src/test/java/com/jiawa/lyw/itinerarycollaboration
    git commit -m "feat: manage itinerary collaboration lifecycle"

### Task 5: 提供受保护的 HTTP 工作流与完整容器集成测试（实现与验证完成，待提交）

**Files:**
- Create: `business/src/main/java/com/jiawa/lyw/itinerarycollaboration/api/ItineraryCollaborationController.java`
- Create: `business/src/main/java/com/jiawa/lyw/itinerarycollaboration/api/ItineraryCollaborationHttpModels.java`
- Create: `business/src/main/java/com/jiawa/lyw/itinerarycollaboration/api/ItineraryCollaborationExceptionHandler.java`
- Test: `business/src/test/java/com/jiawa/lyw/itinerarycollaboration/api/ItineraryCollaborationHttpIT.java`
- Modify: `scripts/run_backend_integration.py`
- Create: `business/src/test/java/com/jiawa/lyw/architecture/ItineraryCollaborationModuleBoundaryTests.java`

**Interfaces:**
- Consumes: Task 4 ItineraryCollaborationApplicationService 与现有 CurrentMemberProvider。
- Produces: 规格的协作 HTTP 端点及容器验收证据。

- [x] **Step 1: 写 MockMvc/Testcontainers 失败测试。**

    mockMvc.perform(post(acceptPath, invitationId).with(jwtMember(88L))
            .contentType(APPLICATION_JSON).content(acceptRequest))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.state").value("ACTIVE"));

覆盖负责人邀请/调整/移除/转让、受邀人接受/拒绝、成员列表、通知分页与仅本人标记已读。每个响应以 CommonResp 包裹并带 Cache-Control no-store；非负责人管理请求不得改变数据。

- [x] **Step 2: 确认端点测试失败。**

Run: `mvn --batch-mode --no-transfer-progress -pl business -Pintegration -Dit.test=ItineraryCollaborationHttpIT verify`

Expected: FAIL，路由和控制器尚不存在。

- [x] **Step 3: 实现 HTTP 映射与架构防回流。**

控制器只从 CurrentMemberProvider 取 actor 并调用协作接口，禁止比较角色、查询 Mapper 或读取身份资料。异常处理将领域校验映射为稳定 CommonResp 错误。ArchUnit 断言协作模块不依赖行程或身份基础设施、行程模块不依赖协作基础设施、Controller 不调用角色解析器。

- [x] **Step 4: 运行 HTTP、架构及容器回归。**

Run: `mvn --batch-mode --no-transfer-progress -pl business "-Dtest=ItineraryCollaborationModuleBoundaryTests" test; python -m scripts.run_backend_integration --containers`

Expected: PASS；新 HTTP IT 被 runner 发现，Docker 容器测试后自动清理。

- [ ] **Step 5: 提交 API 和集成验证。**

    git add business/src/main/java/com/jiawa/lyw/itinerarycollaboration/api business/src/test/java/com/jiawa/lyw/itinerarycollaboration/api business/src/test/java/com/jiawa/lyw/architecture/ItineraryCollaborationModuleBoundaryTests.java scripts/run_backend_integration.py
    git commit -m "feat: expose itinerary collaboration workflow"

### Task 6: 在行程编辑器提供成员协作与站内通知界面（实现与验证完成，待提交）

**Files:**
- Create: `web/src/modules/itinerary-collaboration/collaborationHttp.js`
- Create: `web/src/modules/itinerary-collaboration/collaborationHttp.test.js`
- Create: `web/src/modules/itinerary-collaboration/collaborationState.js`
- Create: `web/src/modules/itinerary-collaboration/collaborationState.test.js`
- Create: `web/src/modules/itinerary-collaboration/ItineraryCollaborationPanel.vue`
- Create: `web/src/modules/itinerary-collaboration/ItineraryCollaborationPanel.test.js`
- Create: `web/src/modules/itinerary-collaboration/CollaborationNotificationList.vue`
- Modify: `web/src/modules/itinerary/ItineraryEditor.vue`
- Modify: `web/src/modules/itinerary/ItineraryEditorPage.test.js`
- Modify: `web/src/modules/itinerary/itinerary.css`

**Interfaces:**
- Consumes: Task 5 HTTP 合约、行程快照 ownerMemberId 和当前会员 ID。
- Produces: 负责人邀请/管理面板、成员接受/拒绝通知入口和以服务端投影为准的禁用状态。

- [x] **Step 1: 写失败的状态和组件测试。**

    it('does not enable write controls for a reader', async () => {
      mountPanel({ actorRole: 'READER', members: [reader] })
      expect(screen.getByRole('button', { name: '邀请成员' })).toBeDisabled()
      expect(screen.queryByRole('button', { name: '调整角色' })).toBeNull()
    })

还要验证邀请成功后显示等待接受，接受通知后重新请求成员投影与行程快照，网络重试复用同一 commandId，前端不把邀请渲染为已生效成员。

- [x] **Step 2: 运行前端测试确认失败。**

Run: `npm test -- --run src/modules/itinerary-collaboration src/modules/itinerary/ItineraryEditorPage.test.js`

Expected: FAIL，新模块不存在。

- [x] **Step 3: 实现最小可访问界面。**

`collaborationHttp.js` 只调用 Task 5 路径并规范化 CommonResp 错误；`collaborationState.js` 生成 UUID 并在同一命令失败重试时复用它。面板的负责人判断只决定视觉可见性，服务端仍是唯一授权点。通知列表只显示当前会员投影，接受/拒绝后发出 changed 事件，由页面重新读取快照。

- [x] **Step 4: 运行相关测试和生产构建。**

Run: `npm test -- --run src/modules/itinerary-collaboration src/modules/itinerary/ItineraryEditorPage.test.js; npm run build`

Expected: PASS；只读成员无编辑入口，构建无错误。

- [ ] **Step 5: 提交前端协作体验。**

    git add web/src/modules/itinerary-collaboration web/src/modules/itinerary/ItineraryEditor.vue web/src/modules/itinerary/ItineraryEditorPage.test.js web/src/modules/itinerary/itinerary.css
    git commit -m "feat: add itinerary collaboration panel"

### Task 7: 收敛数据文档、迁移契约和完整质量门禁（实现与验证完成，待提交）

**Files:**
- Create: `docs/data/itinerary-collaboration.md`
- Modify: `docs/data/itinerary.md`
- Modify: `tests/scripts/migration_specs.py`
- Modify: `tests/scripts/test_itinerary_ci_contract.py`
- Modify: `scripts/security/scan_repository.py`
- Modify: `tests/scripts/security/test_scan_repository.py`

**Interfaces:**
- Consumes: Tasks 1–6 的正式表、端口、端点与架构规则。
- Produces: 可检索的数据事实源、CI 发现的新迁移与防回流安全扫描契约。

- [x] **Step 1: 写失败的文档/扫描契约。**

    self.assertIn('itinerary_collaboration_member', documented_tables)
    self.assertIn('20260912_itinerary_collaboration.sql', migration_links)
    self.assertIn('ItineraryCollaborationHttpIT', integration_runner)
    self.assertIn('ItineraryCollaborationApplicationService', collaboration_document)

安全扫描回归必须证明迁移中的 itinerary_collaboration_expected_columns、indexes、foreign_keys、checks 结构临时表不会被误判为种子数据，而真实 INSERT INTO itinerary_collaboration_member 数据行仍被拒绝。

- [x] **Step 2: 确认契约测试失败。**

Run: `python -m unittest tests.scripts.test_itinerary_ci_contract tests.scripts.security.test_scan_repository -v`

Expected: FAIL，协作数据文档与迁移发现尚未接入。

- [x] **Step 3: 写数据事实源和最小扫描兼容层。**

`docs/data/itinerary-collaboration.md` 说明四张协作表的拥有模块、负责人唯一事实源、关系状态、事务/重放语义、站内通知边界、迁移 dry-run/apply/回滚方法与测试清理方式。`docs/data/itinerary.md` 只新增表名和指向协作文档的链接，不复制字段枚举。扫描器白名单精确到这一个迁移及其 itinerary_collaboration_expected_ 临时结构名，不能放宽真实 INSERT 检测。

- [x] **Step 4: 运行完整验证。**

Run: `python -m unittest discover -s tests -t . -v; mvn --batch-mode --no-transfer-progress clean test; npm test; npm run build; python -m scripts.run_backend_integration --containers; python scripts/security/scan_repository.py .; git diff --check`

Expected: 全部 PASS；扫描输出 finding_count 为 0，Docker Testcontainers 无残留。

- [ ] **Step 5: 提交文档与门禁。**

    git add docs/data tests/scripts scripts/security
    git commit -m "docs: document itinerary collaboration data boundary"

## Plan Self-Review

- 规格中的唯一负责人、接受后授权、三类成员权限、成员变更记录、站内通知、转让原子性、命令幂等、无短信/邮件、模块隔离、迁移收敛、前端流程和全量验证分别由 Task 1–7 覆盖。
- 每个跨模块类型在产出任务中先定义：授权端口在 Task 1，目录和所有权端口在 Task 2，协作仓储在 Task 3，协作服务在 Task 4，HTTP 在 Task 5，前端在 Task 6，文档与 CI 在 Task 7。
- 已核对接口名、参数顺序和角色枚举在各任务之间一致，且每个实现步骤都有精确验证命令。
