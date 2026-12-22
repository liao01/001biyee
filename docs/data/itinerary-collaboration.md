# 行程成员协作数据链路

本文定义行程成员协作的唯一数据事实源、跨模块边界和恢复口径。它只扩展成员关系与协作工作流，不改变行程核心聚合的负责人、版本或普通行程数据事实源。

## 事实源与模块边界

- MySQL 是协作关系、协作命令、变更记录和站内通知的唯一事实源。正式升级脚本为 [`20260912_itinerary_collaboration.sql`](../../sql/migrations/20260912_itinerary_collaboration.sql)，新库的同一表契约位于 [`travel_share.sql`](../../sql/travel_share.sql)。
- **唯一负责人**只保存于 `itinerary.owner_member_id`。协作成员表没有 `owner_member_id`，也没有 `OWNER` 角色；负责人转让在行程所有权与协作关系的同一事务中完成。
- [`ItineraryCollaborationApplicationService`](../../business/src/main/java/com/jiawa/lyw/itinerarycollaboration/application/ItineraryCollaborationApplicationService.java) 是协作模块唯一正式应用边界。它只依赖身份目录和行程所有权的 `application` 接口；其他模块不得访问协作 Mapper、行对象或 SQL。
- 行程模块通过 `ItineraryMemberAccessResolver` 的正式端口查询已接受关系。未接受、拒绝、撤销和移除关系不授予读写权限；角色、邀请、通知和浏览器状态都不是独立授权事实源。
- 同一端口也提供会员全部已接受关系（行程编号与访问级别），供行程模块的“共享给我的行程”列表使用；行程模块只按这些编号读取自己的行程表，不读取协作表。
- HTTP 路由及 CommonResp 结构以 [`ItineraryCollaborationController.java`](../../business/src/main/java/com/jiawa/lyw/itinerarycollaboration/api/ItineraryCollaborationController.java) 为准；可执行工作流契约以 [`ItineraryCollaborationHttpIT.java`](../../business/src/test/java/com/jiawa/lyw/itinerarycollaboration/api/ItineraryCollaborationHttpIT.java) 为准。

## 四张正式协作表

| 表 | 业务事实 | 主要约束与读取口径 |
| --- | --- | --- |
| `itinerary_collaboration_member` | 非负责人协作关系及邀请状态 | `(itinerary_id, member_id)` 唯一。角色只可为 `EDITOR` 或 `READER`；状态为 `INVITED`、`ACTIVE`、`DECLINED`、`REVOKED`、`REMOVED`。只有 `ACTIVE` 关系可参与授权解析。 |
| `itinerary_member_change` | 不可变成员变更审计 | 记录操作者、目标会员、变更类型、可选旧/新角色和发生时间；它是通知所关联的事实，而非可编辑成员当前状态。 |
| `itinerary_collaboration_command` | 协作写命令的幂等保留与结果 | `command_id` 全局唯一，绑定操作者、操作、行程和 SHA-256 规范化请求摘要；只保留最小结果，不保存原始命令 JSON。 |
| `itinerary_collaboration_notification` | 当前会员的站内协作通知 | 由变更记录派生，唯一键防止同一变更重复投递；按收件人分页读取，已读状态仅由该收件人更新。 |

会员关系是显式状态机：负责人可邀请、调整角色、移除或转让；受邀会员只能接受或拒绝自己的邀请。接受后才成为 `ACTIVE`，并立即参与行程读取/编辑判定；拒绝、撤销或移除后立即失效。这里不使用短信验证、邮件验证码、邀请链接、外部消息投递或通用聊天。身份目录仅用于定位已验证会员，邀请本身通过站内通知完成。

## 写入、读取与事务

每个协作写命令都带 UUID `commandId`。服务在一个 `READ_COMMITTED` 事务内验证权限，按操作者、操作、行程和规范化摘要保留或验证命令，再锁定所需成员关系，写入关系、不可变变更、站内通知与命令结果。通过权限检查后，相同 UUID、操作者、操作和摘要的重试返回原结果。其他复用请求会被拒绝。

负责人管理操作先验证访问权限，再锁定对应的行程行并复核负责人身份。负责人转让使用同一行锁，因此成员变更不会依据转让前的身份写入。已接受的阅读者访问负责人管理接口会得到稳定的权限错误；无访问权的会员与不存在的行程保持相同的“未找到”外部语义，避免暴露资源归属。成员列表只对负责人或已接受协作者开放；待处理邀请列表只返回当前会员自己的记录，使受邀者在未获得行程读取权限前仍可接受或拒绝。

负责人转让会锁定目标活跃关系，以期望行程版本原子更新 `itinerary.owner_member_id`，将旧负责人写成活跃 `EDITOR` 关系，并移除新负责人的非负责人关系；随后写入一条变更和双方的站内通知。任一通知、审计或幂等写入失败都会使整个事务回滚。

## 迁移、恢复与测试

迁移默认 dry-run；仅显式设置 `@apply_itinerary_collaboration_migration = 1` 才创建或收敛空协作表。脚本用临时 `itinerary_collaboration_expected_*` 结构表核验列、索引、外键与 CHECK。已存在非空且结构不兼容的协作表会中止，不会删除或臆造业务数据。

上线前必须先完成数据库备份与 schema 证据保存。尚未产生协作数据时，可在停止协作写流量后按外键逆序删除通知、变更、命令和成员表，并恢复应用版本；已有协作数据时禁止删表回滚，应恢复到隔离库核对关系、变更、命令和通知数量，再用经评审的前向迁移修复。共享或生产数据库的迁移需要单独授权，本文不代表已部署。

迁移回归、仓储和 HTTP 集成测试使用随机隔离 Testcontainers schema，或带 `IT-TEST-#21-` 前缀的可识别数据；测试结束按协作表到行程、会员的外键方向精确清理，不连接生产环境。安全扫描只豁免本迁移中这五类临时结构表的 `INSERT`，真实 `INSERT INTO itinerary_collaboration_member` 仍会被识别为数据行。

## 移动端更新兼容

移动端更新成员角色和通知已读状态时，通过 POST 访问原有 PATCH 路径。两种方法共用[后端处理方法](../../business/src/main/java/com/jiawa/lyw/itinerarycollaboration/api/ItineraryCollaborationController.java)，沿用相同的鉴权、请求体和持久化逻辑。当前路由以控制器为准，[路由测试](../../business/src/test/java/com/jiawa/lyw/MobileUpdateMappingTests.java)验证两种方法的处理入口一致。旧服务升级前不能使用移动端新增的更新入口。
