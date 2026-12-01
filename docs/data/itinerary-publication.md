# 公开行程数据链路

## 事实源

当前公开状态由 MySQL `itinerary_publication` 决定。有该行程的记录即公开，原行程没有发布记录时保持私有。基线见 [travel_share.sql](../../sql/travel_share.sql)，已运行数据库通过 [20261125_itinerary_publication.sql](../../sql/migrations/20261125_itinerary_publication.sql) 升级。

| 字段 | 含义 |
| --- | --- |
| `itinerary_id` | 原行程的内部外键和发布记录主键，由服务端使用 |
| `public_id` | 本次公开快照的独立 UUID，公开链接和复制都使用这个标识 |
| `published_at` | 服务端确认发布的时间 |
| `public_plan` | 仅含公开字段的不可变快照，结构以 [PublicPlan](../../business/src/main/java/com/jiawa/lyw/itinerary/application/ItineraryPublicationApplicationService.java) 为准 |

负责人通过编辑器核对公开标题、目的地名和安排标题，可先改写任意文字。已确认文本和同一预览版本的计划日期、时区及安排时间形成公开快照。成员信息、原始私人标题文本（除非负责人明确选作公开文本）、私人备注、费用、地点名称和地址、经纬度、供应商数据、预订和执行记录不自动进入快照。对用户选择公开的文字仍需人工核对。后续的内容风险分流由 #29 接入。

## 访问和写入

正式接口以 [ItineraryPublicationController.java](../../business/src/main/java/com/jiawa/lyw/itinerary/api/ItineraryPublicationController.java) 为准。

- 只有当前行程负责人能读取管理状态与发起公开或撤回。服务端在事务内锁定原行程，校验负责人和所确认的行程版本，并递增行程版本，阻止旧的公开命令覆盖撤回决定。命令幂等结果由核心行程命令表保存；公开状态独立于行程生命周期。
- 匿名用户可以凭公开 UUID 读取已发布快照。未发布、撤回与未知 UUID 读取统一返回未找到。关闭公开及再次发布都会使旧 URL 失效。HTTP 响应使用 `Cache-Control: no-store`。
- 复制需要会员登录和命令 UUID。复制锁定当前公开快照，使撤回与复制按先后顺序生效。只用公开内容创建新草稿，为行程、目的地、日程日和安排生成独立 ID。原行程的后续编辑和撤回不影响已创建的草稿。相同成员以同一命令重试始终返回同一个草稿，即使公开页随后已撤回。
- 发现与索引应通过 [ItineraryPublicationApplicationService](../../business/src/main/java/com/jiawa/lyw/itinerary/application/ItineraryPublicationApplicationService.java) 获取公开内容，并以当前公开快照存在性校验可见性。搜索索引或页面缓存只可作为派生投影。
- 重建投影可调用应用接口的 `publicationsAfter`，按公开 UUID 顺序分批枚举当前快照；分页不暴露原行程 ID。该接口本身不提供索引同步或重建功能。

## 迁移与恢复

迁移默认 dry-run。在已备份且获准修改的目标数据库中，显式设置 `@apply_itinerary_publication_migration = 1` 才创建缺失表。核对缺失表、引擎、列、索引、外键和检查约束的差异计数均为零。迁移不回填、不自动发布，也不更改现有行程。已有不兼容同名表会保留原数据并报告错误。

恢复时先停止公开写入。若表为空，可恢复旧版应用并保留空表。若已有快照，先在隔离库验证备份中的公开状态与快照，再使用前向修复。不要为回滚清除原行程或独立副本。
