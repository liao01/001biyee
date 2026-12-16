# 2026-12-15 后端依赖漏洞审计（#32）

此前 CI 只审计两个前端的 npm 依赖，后端 Maven 依赖没有自动化漏洞检查。本次用 [OSV-Scanner](https://github.com/google/osv-scanner) v2.7.1 对 `pom.xml`、`business/pom.xml`、`gengerator/pom.xml` 做传递依赖扫描。扫描只向公开漏洞库查询依赖坐标，不上传源码。二进制从官方 GitHub Release 下载，按发布方校验和核对。

## 升级前（master d97ea15）

35 个包、146 组漏洞（同一漏洞的别名合为一组），其中约 20 组 CVSS ≥ 9。主要来源：

- Spring Boot 3.4.10：内嵌 Tomcat 10.1.46（20 组）、Spring Framework 6.2.11、Netty 4.1.119、Jackson 2.18.3、Spring Data、Actuator。3.4 已不在开源支持期。
- 直接依赖：hutool 5.8.10、fastjson 1.2.83、`mysql:mysql-connector-java` 8.0.28（已迁移为新坐标，旧坐标不再发布修复）及其带入的 protobuf 3.11.4、kaptcha 2.3.2。
- LangChain4j 1.0.0-beta3 带入的 OpenNLP 1.9.4。
- 原因之一：LangChain4j BOM 继承了旧版 Jackson、Netty、Reactor 与 AssertJ 的版本管理，导入的 BOM 会覆盖 Spring Boot 父 POM 的同名管理，所以即使 Spring Boot 管理了较新版本，实际解析的仍是旧版本。

## 处理

全部在原主版本线内升级，不改业务代码（kaptcha 见下）：

| 依赖 | 原版本 | 新版本 | 方式 |
| --- | --- | --- | --- |
| Spring Boot | 3.4.10 | 3.5.16 | 父 POM，并先导入 `spring-boot-dependencies`，避免被 LangChain4j BOM 覆盖 |
| Spring Framework | 6.2.11 | 6.2.19 | 随 Spring Boot |
| Tomcat | 10.1.46 | 10.1.63 | `tomcat.version` |
| Jackson | 2.18.3 | 2.21.10 | 先导入 `jackson-bom` |
| Netty | 4.1.119 | 4.1.142 | 先导入 `netty-bom` |
| log4j-api / log4j-to-slf4j | 2.24.3 | 2.25.6 | 先导入 `log4j-bom` |
| commons-lang3 | 3.17.0 | 3.18.0 | `commons-lang3.version` |
| commons-compress（仅测试期） | 1.24.0 | 1.28.0 | 依赖管理 |
| hutool | 5.8.10 | 5.8.48 | 依赖管理 |
| fastjson | 1.2.83 | 1.2.84 | 依赖管理 |
| MySQL 驱动 | `mysql:mysql-connector-java` 8.0.28 | `com.mysql:mysql-connector-j` 9.7.0 | 新坐标，版本由 Spring Boot 管理；代码生成器插件同步 |
| OpenNLP | 1.9.4 | 1.9.5 | 依赖管理 |

升级后剩余 5 个漏洞编号，逐个核对后登记在根目录 `osv-scanner.toml`（每条带原因，2027-06-30 到期后扫描重新失败）：

| 编号 | 包 | 结论 |
| --- | --- | --- |
| GHSA-8q89-pwhh-7wfq（CVE-2018-18531） | kaptcha 2.3.2 | 默认文本生成器用 `java.util.Random`，可预测；上游无修复。**已缓解**：两个验证码 Bean 改用 `SecureKaptchaTextProducer`（`SecureRandom`），`KaptchaConfigTests` 防回流 |
| GHSA-549f-4rpc-3rw9 | spring-web 6.2.19 | 只影响 JSP / 模板视图的 `EscapedErrors`；项目没有 JSP 或模板视图。6.2 无开源修复 |
| GHSA-9qf2-26p9-2q2q | spring-webflux 6.2.19 | 只影响 WebFlux 函数式端点；项目运行在 Servlet 栈，没有 `RouterFunction` |
| GHSA-j9f9-w8pj-32f8 | spring-webmvc / webflux 6.2.19 | 只影响渲染视图片段的 SSE；项目的流式接口直接返回文本 |
| GHSA-pc63-qcmh-9cmg | spring-webmvc 6.2.19 | 只影响 `XsltView`；项目不使用 |

不可利用的判断依据：在 `business/src/main` 与 `business/pom.xml` 中检索 `XsltView`、`EscapedErrors`、`BindStatus`、JSP、`FragmentsRendering`、`ModelAndView`、`RouterFunction`、`RequestPredicates`、`ServerResponse`、模板引擎 starter 与 `tomcat-embed-jasper`，均无命中。

彻底消除后 4 项需要升级到 Spring Boot 4 / Spring Framework 7，属于独立的迁移任务，不在 #32 范围内。

## 持续检查

CI 的 “Backend and security” 任务新增 “Audit backend dependencies (OSV-Scanner)” 步骤：下载固定版本的扫描器并按 `.github/osv-scanner.sha256` 核对 SHA-256（升级版本时与工作流中的版本号一起修改），然后带 `osv-scanner.toml` 扫描三个 POM，发现未登记的漏洞即失败。

## 验证

- 升级后扫描：`No issues found`（过滤 5 个已登记编号）。
- 升级回归：hutool 5.8.10 → 5.8.48 后，解析出的 JWT 数字声明变为 `NumberWithFormat`，`JwtAccessTokenService` 只接受 `Integer`/`Long`，导致所有会员访问凭据被拒绝。单元测试和 HTTP 集成测试没有覆盖“签发后再经 hutool 解析”的完整往返，是浏览器旅程发现的。已修复并新增 `JwtAccessTokenServiceTests`（往返、过期、篡改、异钥、非整数时间声明、超长有效期）。管理端 `JwtUtil` 走 hutool 自带校验，举报与申诉旅程覆盖了它。
- 后端完整测试、浏览器旅程等结果见 PR 描述与[产品化验收检查](../runbooks/2026-12-12-production-readiness-check.md)。

## 发布

依赖升级随本分支合入 `master` 后进入下一次发布；其他发布线是否同步由维护者决定。
