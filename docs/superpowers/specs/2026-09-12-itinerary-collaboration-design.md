# 行程成员协作设计

## 状态

设计已根据“邀请须由受邀人接受”的确认完成，待审阅后编写实施计划。对应 GitHub Issue #21，父事项为 #12，依赖 #17 已完成。第一版只交付站内协作，不使用短信验证、邮件验证码或任何即时通信能力。

## 目标与边界

一份旅行行程始终只有一名**行程负责人**。负责人可以邀请、移除成员、调整可编辑成员与只读成员角色，并转让负责人；受邀人接受后才获得访问权。可编辑成员可以使用既有行程命令修改概览、目的地、日程日和行程条目；只读成员只能读取。系统在后端而非页面按钮中执行全部对象级权限判断。

本阶段不实现邀请链接、短信或邮件验证、群聊、通用消息中心、公开分享或把成员关系复制进 `itinerary`。AI 修订建议仍遵循词汇表中“建议确认由行程负责人执行”的既有规则；预订参考与地图继续通过行程的正式访问接口获得可编辑或只读权限。

## 正式领域语言

`CONTEXT.md` 新增**行程成员**、**行程邀请**、**成员变更记录**和**行程协作通知**。邀请不是成员关系：其状态为待接受、已接受、已拒绝或已撤销；只有已接受的非负责人行程成员携带可编辑或只读角色。负责人只由 `itinerary.owner_member_id` 定义，绝不在成员表中保存第二个负责人事实。

成员变更记录是追加式追溯事实，记录邀请、接受、拒绝、撤销、角色调整、移除与负责人转让。行程协作通知是收件人的站内消息；它与对应变更在同一事务写入，不承担邮件或短信投递。

## 模块与授权设计

新增深模块 `itinerarycollaboration`，包含 `api`、`application`、`domain`、`infrastructure`。它拥有成员、邀请/关系状态、变更记录、协作命令幂等性和站内通知。其 MyBatis Mapper、行对象、SQL 及 HTTP DTO 均保持模块内部。

行程模块仍是旅行行程、负责人、版本和行程命令的事实源。它把 `ItineraryAccessPolicy` 从“只比较负责人”扩展为带 `itineraryId` 的单一授权接缝；`CollaborativeItineraryAccessPolicy` 先认可负责人，再通过行程模块声明的最小 `ItineraryMemberAccessResolver` 端口判断已接受成员的 `EDITOR` 或 `READER` 权限。这样行程模块不导入协作模块的类型，协作模块也不访问行程 Mapper、仓储或 SQL。

协作管理用例通过行程模块正式接口 `ItineraryOwnershipApplicationService` 校验负责人、读取最小行程上下文，并在负责人转让时执行受版本保护的所有权更新。协作模块只依赖身份模块新增的 `MemberDirectoryApplicationService` 查询已验证、可被邀请的会员展示资料；不接触 `identity.infrastructure`。上述边界由 ArchUnit 规则锁定：协作模块不得依赖行程或身份基础设施，行程模块不得依赖协作基础设施，Controller 不得自行比较角色。

## 数据与事务

新增以下 MySQL 正式表，由 `itinerarycollaboration` 独占：

| 表 | 用途 |
| --- | --- |
| `itinerary_collaboration_member` | 每个非负责人会员在一份行程上的当前邀请/成员状态、角色及关键时间。`(itinerary_id, member_id)` 唯一。 |
| `itinerary_member_change` | 不可变的成员变更记录，关联行程、操作者、目标会员及变更类型。 |
| `itinerary_collaboration_command` | 协作写命令的 UUID、操作者、操作名、规范化摘要与重放结果。 |
| `itinerary_collaboration_notification` | 收件人的未读/已读站内协作通知，关联成员变更与行程。 |

所有表引用 `itinerary` 与 `member`，角色只允许 `EDITOR`、`READER`，关系状态只允许 `INVITED`、`ACTIVE`、`DECLINED`、`REVOKED`、`REMOVED`。负责人转让会在同一 `READ_COMMITTED` 事务内锁定行程：验证接受中的目标成员、更新 `itinerary.owner_member_id` 和行程版本、将原负责人置为可编辑成员、将新负责人从非负责人成员关系中移除，并写入变更记录与双方通知。任何失败都会回滚所有这些写入。

迁移 `20260912_itinerary_collaboration.sql` 同步空库基线，默认 dry-run、显式 apply、可重复执行、差异统计和旧规则残留检查；它只创建结构，绝不写入成员、邀请、通知或测试数据。数据文档会把行程核心与协作表的所有权边界写清楚。

## 用例与 HTTP 契约

所有端点使用现有 Bearer 身份、`CommonResp` 外壳和 `Cache-Control: no-store`。所有协作写入携带 UUID `commandId`；同一会员、操作与规范化请求相同时才重放，其余复用被拒绝。

| 方法与路径 | 行为 |
| --- | --- |
| `GET /web/itineraries/{itineraryId}/members` | 负责人、可编辑成员和只读成员都可读取的当前成员投影；负责人从行程事实源组合而来。 |
| `POST /web/itineraries/{itineraryId}/member-invitations` | 仅负责人；按已验证邮箱定位目标会员，创建或重新发起邀请与站内通知。 |
| `POST /web/itinerary-member-invitations/{invitationId}/accept` | 仅受邀人；接受后成为所邀角色成员。 |
| `POST /web/itinerary-member-invitations/{invitationId}/decline` | 仅受邀人；拒绝邀请并通知负责人。 |
| `PATCH /web/itineraries/{itineraryId}/members/{memberId}` | 仅负责人；在可编辑与只读角色间调整已接受成员。 |
| `DELETE /web/itineraries/{itineraryId}/members/{memberId}` | 仅负责人；移除非负责人行程成员。 |
| `POST /web/itineraries/{itineraryId}/ownership-transfers` | 仅负责人；将负责人转让给一个已接受成员，使用当前行程版本。 |
| `GET /web/itinerary-collaboration-notifications`、`PATCH /web/itinerary-collaboration-notifications/{id}/read` | 当前会员读取和标记自己的站内协作通知。 |

邀请不能邀请负责人本人、未知或未验证账号、已是当前成员的账号；目标邮箱不回显给无关用户。未接受、已拒绝、已撤销或已移除的关系没有任何读取或编辑权限。所有无权限行程读取继续使用既有“不存在”语义，不泄露行程归属；负责人专属接口稳定返回权限错误而不执行部分写入。

## 前端流程

行程编辑页新增“成员协作”面板。负责人输入会员邮箱并选择“可编辑”或“只读”；操作后显示待接受状态，不能把邀请当作已生效成员。成员列表从服务端投影渲染，负责人专属操作对非负责人不可用，但后端始终再次校验。

通知入口显示未读协作通知。受邀人通过通知进入接受/拒绝操作；接受成功后重新读取行程快照和成员投影。只读成员进入编辑页时使用相同快照，但所有写操作与 AI 规划入口均禁用；可编辑成员保留普通行程编辑与预订参考确认能力。前端不缓存或猜测角色结论，不伪造通知。

## 验证与验收

单元与 HTTP 集成测试覆盖：邀请不立即授权、接受后角色生效、拒绝/移除立即失效、编辑者能修改核心行程、只读成员的每个写端点被拒绝、负责人专属操作被拒绝、负责人转让原子且唯一、通知和变更记录与成功变更一起持久化、命令重放与并发版本冲突安全。

迁移测试覆盖空库基线、重复应用、约束和旧字段残留；ArchUnit 覆盖上述双向基础设施隔离与唯一权限接缝。受影响的后端、前端、Python 迁移契约、Docker Testcontainers 集成套件及安全扫描均需通过后才能交付。
