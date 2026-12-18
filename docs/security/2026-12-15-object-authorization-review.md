# 2026-12-15 对象级权限核对（#32）

范围：`master`（d97ea15）上 `business/` 的全部 33 个控制器、约 160 个 HTTP 入口，以 `chore/issue-32-acceptance` 分支的修复为准。方法：逐个控制器确认（1）入口由哪个拦截器保护；（2）操作者身份从哪里取得，是否接受客户端提供的会员编号；（3）读写对象时是否按归属或访问策略过滤；（4）是否有测试证明越权被拒绝。只做代码阅读和本地测试，没有访问任何部署环境。

## 入口保护

`config/SpringMvcConfig.java` 注册两个拦截器：

- `/web/**` → `WebLoginInterceptor`，经正式身份事实源 `CurrentMemberProvider` 校验访问凭据，失败返回 401。白名单只包含注册、验证、登录、刷新、登出、密码重置、图片验证码、帖子分类与列表与详情、发现页、公开行程（`/web/public-itineraries/*`，单段通配，因此 `/{publicId}/copies` 仍需登录）和评论列表。
- `/admin/**` → `AdminLoginInterceptor`，只接受管理员 JWT，拒绝带 `sub` 的会员令牌（hotfix5 修复，带回归测试）。白名单只有管理员登录和图片验证码。

不在这两个前缀下的入口没有登录要求：`/uploads/**` 图片读取（hotfix5 已限制为上传目录内的图片文件，带回归测试）和 `TestController` 的 `/hello`、`/count`、`/query`。后两个读取的 `demo` 表不在数据库基线中，调用只会报错、不泄露数据；记为清理项。Actuator 在 Nginx 层返回 404，`prod` profile 只暴露 health、info、prometheus，且不显示明细。

## 逐模块结果

| 模块 / 控制器 | 身份来源 | 对象归属检查 | 越权测试 |
| --- | --- | --- | --- |
| `identity` | `CurrentMemberProvider` | 只操作当前会员自己的会话与凭据 | `IdentityHttpIT`（刷新轮换、登出撤销、重置后全部失效、到期即拒绝） |
| `itinerary`（含公开与复制） | `CurrentMemberProvider` | `ItineraryAccessPolicy`：负责人、可编辑成员、只读成员 | `readerCanReadButCannotEditTheItinerary`、`onlyOwnerPublishesTheReviewedPlanWithoutPrivateDataAndCanWithdrawIt` |
| `itinerarycollaboration` | `CurrentMemberProvider` | 只有负责人管理成员；路径中的 `memberId` 是被管理对象，不是操作者 | `activeReaderCannotManageMembersAndTheRequestDoesNotWriteCollaborationFacts` |
| `itineraryexpense` | `CurrentMemberProvider` | 访问策略 + 个人费用只对付款人可见 | `sharedExpenseCanBeReadButNotWrittenByReaderAndPersonalExpenseStaysPrivate` |
| `itineraryexecution` | `CurrentMemberProvider` | 访问策略，只有进行中的行程可写 | `onlyActiveTripRecordsAVisitOnceAndDoesNotModifyThePlan`、`linkedPersonalExpenseIsAtomicAndVisibleOnlyToThePayer` |
| `itinerarymap`、`bookingreference` | `CurrentMemberProvider` | 不自带角色判断，经行程模块端口（`putPlace`、`dayMapInput` 等）带操作者编号调用，由访问策略裁决 | 由行程模块访问策略测试覆盖 |
| `itineraryplanning` | `CurrentMemberProvider` | 规划请求与建议按 `ownerMemberId` 过滤，先读取行程以经过访问策略 | **新增** `anotherMemberCannotReadGenerateOrDecideTheOwnersPlanning` |
| `travelogue` | `CurrentMemberProvider` | 只有已完成行程的负责人 | `completedOwnerCanReviewSaveAndPublishExactlyOnce`（他人请求返回 404） |
| `recommendation`、偏好 | `CurrentMemberProvider` | 只读写当前会员的偏好与信号 | `membersCanMaintainTheirOwnPreferencesWithoutExposingThemToOthers`、`onlyCurrentMembersActiveSignalsAffectThePublicResponse` |
| `moderation`（举报、申诉、复核） | 会员与管理员上下文 | 证据附件只对管理员可见；原处理人不能复核自己的决定 | `oneReportPerPublicRevisionAndOnlyAdminsSeeEvidence`、浏览器旅程“举报与申诉” |
| `operations`、`discovery` 重建 | 管理员上下文 | 只在 `/admin/**` 下 | 管理端拦截器测试 |
| 帖子、评论、点赞收藏、关注、浏览记录、资料 | `LoginMemberContext`（由拦截器从 `CurrentMemberProvider` 桥接） | 写操作在服务层用当前会员编号限定，例如 `updateStatusForAuthor`、评论删除按 `user_id` 过滤 | 评论所有权测试、`PostDeleteAuthorizationIT` |
| 小智对话 `XiaozhiController` | **修复前：无**，见下文 | **修复后**：对话记忆键由当前会员编号派生 | **新增** `XiaozhiMemoryIsolationTests` |

接受 `userId` 查询参数的几个旧接口（他人已发布帖子、他人收藏列表、公开资料、点赞与粉丝计数）只返回已发布内容或公开资料字段，不含邮箱、手机号或口令摘要；这是社区展示的产品选择，不是越权。

## 发现与处理

### 1. 小智对话记忆可跨会员读取（已修复）

- 问题：`POST /web/xiaozhi/chat` 直接使用请求体中的 `memoryId` 作为 MongoDB 对话记忆键，没有绑定当前会员。前端用 UUID 前 6 个十六进制字符换算该编号，取值空间约 1677 万，可枚举。任意登录会员提交他人的编号，模型会带着他人最近 10 条对话作为上下文回答，可能复述他人对话内容，也会向他人记忆写入内容。
- 修复：记忆键改为服务端生成的 `member:{会员编号}:conversation:{客户端编号}`，在请求线程内从 `CurrentMemberProvider` 取得会员编号；客户端编号只区分同一会员的不同对话。`Assistant.chat` 的记忆参数改为字符串。
- 数据影响：已有按整数编号保存的记忆文档不再被读取（相当于每位会员的对话上下文重新开始），不需要迁移；需要时可按 `memoryId` 为整数的条件人工清理。
- 测试：`XiaozhiMemoryIsolationTests`（同一客户端编号在不同会员之间不共享，同一会员稳定，缺省编号也按会员隔离）；`StreamingMetricsTests` 同步更新。

### 2. 规划模块把“他人行程”报为 400（已修复）

外人访问他人行程的规划请求时，访问策略正确拒绝，但规划模块的异常处理把 `ITINERARY_NOT_FOUND` 映射成 400 `INVALID_REQUEST`，与行程模块的 404 不一致。现在映射为 404 `PLANNING_NOT_FOUND`，与“不存在”无法区分。用户端把 `PLANNING_NOT_FOUND` 当作“尚无规划”处理，不受影响。

### 3. 已知但不阻塞

- 管理端只有单一管理员角色，任何管理员都能管理其他管理员账户；这是现有设计边界。
- `TestController` 遗留的 `/hello`、`/count`、`/query` 无登录要求；`demo` 表不存在，不泄露数据，建议后续删除。
- `prod` profile 强制安全 Cookie，部署环境必须提供 HTTPS，见部署设计。

## 验证

- `XiaozhiMemoryIsolationTests`（3 项）、`StreamingMetricsTests`（2 项）通过。
- `ItineraryPlanningHttpIT`（4 项，含新增越权测试）在一次性 MySQL 8.4.6 容器上通过；容器带 `lyw.purpose=issue32-it` 标签，结束后删除。
