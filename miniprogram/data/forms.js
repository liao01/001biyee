// [提交按钮, [字段标识, 标签, 输入类型或下拉选项, 初始值]]
const email=['email','邮箱']
const password=['password','密码','password']
const dates=[['startDate','开始日期','date'],['endDate','结束日期','date']]
const kind=['type','类别',[['HOTEL','酒店'],['TRAIN','火车'],['FLIGHT','航班']]]
const overview=[['title','行程标题'],...dates,['timeZone','行程时区','text','Asia/Shanghai'],['baseCurrency','基准币种','text','CNY']]
const expense=[['amount','金额','digit'],['type','费用种类'],['category','费用分类'],['visibility','可见范围'],['description','说明']]
module.exports={
  旅行偏好:['保存并更新推荐',['destinationTypes','目的地（逗号分隔）'],['interests','兴趣（逗号分隔）'],['pace','旅行节奏'],['budgetAmount','预算','digit'],['budgetCurrency','预算币种']],
  登录:['登录',email,password],
  注册:['注册并验证邮箱',email,password,['confirm','确认密码','password']],
  找回密码:['发送重置邮件',email],
  设置新密码:['更新密码',['token','重置链接或重置码','password'],['newPassword','新密码','password'],['confirm','确认密码','password']],
  验证邮箱:['验证邮箱',['token','验证链接或验证码','password']],
  编辑资料:['保存资料',['username','用户名'],['gender','性别',[[0,'保密'],[1,'男'],[2,'女']]],['birthday','生日','date'],['location','所在地'],['bio','个人简介','long']],
  创建行程:['创建并安排每一天',...overview,['destination','目的地']],
  行程概览:['保存概览',...overview],
  行程目的地:['保存目的地'],
  日程安排:['保存安排',['title','安排标题'],['dayId','日期'],['placeName','地点'],['startTime','开始时间（HH:mm）'],['endTime','结束时间（HH:mm）'],['notes','备注','long'],['estimatedCost','预计费用','digit']],
  编辑游记:['保存草稿',['title','标题'],['content','游记正文','long']],
  申诉:['提交申诉',['reason','申诉理由','long']],
  举报内容:['提交举报',['reason','举报原因','long']],
  邀请成员:['发送邀请',['inviteeEmail','对方邮箱'],['role','协作权限',[['READER','只读'],['EDITOR','可编辑']]]],
  手动添加参考:['保存参考',kind,['title','预订名称'],['placeName','地点'],['referencePrice','参考价（可选）','digit'],['summary','备注']],
  检索预订参考:['查找参考',kind,['origin','出发地'],['destination','目的地'],...dates],
  新增费用:['保存费用',...expense],
  更正费用:['保存更正',...expense],
  智能规划:['生成规划建议',['partySize','人数','number','1'],['budgetAmount','预算','digit'],['pace','行程节奏'],['notes','出行偏好与补充要求','long']]
}
