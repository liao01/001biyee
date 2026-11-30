# Dify 游记工作流接入清单

本清单用于配置现有服务器上的独立 Workflow，不包含创建、发布或部署授权。配置变量名称以 `.env.example` 为准，真实地址、密钥和 HMAC 密钥只由本地忽略文件或部署平台 Secrets 注入，不记录在仓库、日志或截图中。

响应超时配置不得超过 240 秒，数据库生成租约为 5 分钟。应用调用 Workflow blocking API，输入 `contract_version` 为 `travelogue/v1`，`travelogue_input_json` 为用户审阅过的结构化 JSON。工作流输出节点须提供非空字符串 `title` 和 `content`，可选 `model_name`；标准 Dify 响应需包含成功状态及 `workflow_run_id`。工作流可按需检索用户已有的知识库，但不能调用业务写接口，不能添加未经用户确认的个人身份、费用或精确位置。模型内容需要用户检查，不会自动发布。

开发与 CI 使用本地替身；真实服务器的 Workflow、知识库绑定及凭据均未配置或验证。后续上线时须在获得相应授权后分别配置并用不含真实个人数据的测试数据验收。
