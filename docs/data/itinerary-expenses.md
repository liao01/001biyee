# 行程费用数据链路

适用于 #22 分类预算与共同费用分摊。

## 事实源

MySQL 的 `itinerary_expense` 保存不可覆盖的费用及更正记录。新版本通过 `replaces_expense_id` 引用同一个付款成员在同一行程内的旧版本。未被引用的版本才参与当前视图和汇总。数据库以唯一约束保证每个旧版本最多对应一个新版本。

`itinerary_expense_share` 保存每笔共同费用的成员份额。服务端按会员 ID 排序等额分到分并分配余数。变更后保留每个版本原有的份额。`itinerary_expense_command` 保存命令 UUID、操作者、行程、请求摘要和结果 ID，三个表在同一事务内写入。

类别、种类和可见范围由 [ExpenseModels.java](../../business/src/main/java/com/jiawa/lyw/itineraryexpense/domain/ExpenseModels.java) 定义。页面使用服务端返回的标签和当前可登记的费用种类。分类汇总分开计算币种、费用种类及可见范围。结算建议仅使用当前用户可见的实际共同费用，由每笔费用的参与者向付款人的份额产生，按币种和双方合并、双向抵消，不跨第三人压缩；只返回涉及当前用户的结算和当前用户自己的净额。新写入使用当前行程基础币种。变更基础币种后，历史金额和币种保持不变，汇总不会折算。结算建议只供成员线下核对。

## 权限与事务

行程成员从 `GET /web/itineraries/{itineraryId}/expenses` 读取当前费用和结算建议。共同费用仅对该笔付款成员和参与成员可见，个人费用仅对付款成员可见。所有读取首先要求当前行程访问权限，成员退出后不再能读取。汇总和结算仅基于当前用户可见的费用，更正链只由对应的付款成员读取。所有费用响应设置 `Cache-Control: no-store`。

登记和更正由当前有编辑权限的会员发起，付款成员取当前身份。写入前通过 [ItineraryFinancialAccessApplicationService](../../business/src/main/java/com/jiawa/lyw/itinerary/application/ItineraryFinancialAccessApplicationService.java) 锁定行程并复核权限，与改变行程状态和协作角色的操作串行。共同费用可选择当时有效的成员。已退出成员不会出现在新记录的参与成员选项，但旧份额仍用于结算。

后续行程执行模块可通过 [ItineraryExpenseApplicationService](../../business/src/main/java/com/jiawa/lyw/itineraryexpense/application/ItineraryExpenseApplicationService.java) 的 `create` 方法登记实际费用，费用写入会加入调用方事务。行程条目的预计成本和预订参考价格独立维护。公开行程和游记生成不读取此处的费用、成员分摊和结算字段。

## 迁移与恢复

正式增量脚本为 [20260913_itinerary_expenses.sql](../../sql/migrations/20260913_itinerary_expenses.sql)，新库使用 [travel_share.sql](../../sql/travel_share.sql)。默认 dry-run 只报告结构差异，包括各表缺失与漂移情况。只有显式设置 `@apply_itinerary_expenses_migration = 1` 才创建缺失表或恢复无费用事实的漂移表。遇到非空漂移应停止发布并核对备份、现有约束与数据，不自动删除或覆盖。

回滚应用时保留已有费用记录。修复结构前先停止写入并保存备份，恢复到隔离库核对记录、份额与命令数量和更正链完整性。变更共享或生产环境须有对应的独立授权。
