# 2026-12-15 备份恢复与部署回滚演练记录（本机隔离环境）

批次：`issue32-drill`。对应 #32 验收项“备份恢复演练和部署回滚演练记录恢复点、恢复时间与结果”。

## 授权范围与环境

- 只在开发机的 WSL2 Docker（Ubuntu 24.04、Docker Engine）中执行，**没有连接生产服务器**，没有读取或复制任何生产数据。所有数据都是本次生成的演练数据（`drill-` 前缀、`example.test` 邮箱、虚构的演示手机号），不含真实个人信息。
- 演练根目录位于 WSL 内 `~/lyw32/drill`，容器带 `lyw.purpose=issue32-drill` 标签；运行秘密（数据库、Mongo、Redis 口令、JWT 签名密钥）随机生成，只保存在演练根目录 `secrets/`（权限 700），没有进入仓库、终端输出或本记录。外部服务（DeepSeek、通义、Dify、高德、邮件、内容安全）全部使用占位值或不可达地址。
- 用 `deploy/compose.yaml` 的服务定义起完整栈。生产中 Dify 的边缘 Nginx 用一个只包含 `deploy/nginx/lyw-locations.conf.inc` 的 Nginx 容器代替，只发布在 `127.0.0.1:38080`；`dify_default` 是演练时新建、带标签的本地网络，不连接任何 Dify 服务。
- hotfix6 的 Compose 把 `/opt/lyw` 写死，演练时只把这三个路径前缀替换为演练根目录，服务定义其他部分不变；候选版本使用仓库 Compose 的 `LYW_DATA_ROOT`、`LYW_RELEASE_ROOT`、`RELEASE_ID`、`LYW_RUNTIME_ENV_FILE` 参数。
- 时间均为本机时间。WSL 的时区标签与 Windows 不一致，记录只取时钟读数和差值。

## 发布与镜像

| 发布 | 来源 | 后端镜像 | 前端镜像 |
|---|---|---|---|
| hotfix6（上一个发布线） | `hotfix/hotfix6-admin-redirect` @ `ca9ef59`，`git archive` 导出后本机构建 | `lyw-backend:hotfix6` `sha256:4b8015ce62d7…` | `lyw-frontend:hotfix6` `sha256:45b8c20fa1ad…` |
| candidate（master + #32 分支改动） | `master` @ `d97ea15` 加本分支工作区，`-P deployment` 构建 | `lyw-backend:candidate` `sha256:50b4aa456ce2…` | `lyw-frontend:candidate` `sha256:3ed4a3d876d8…` |

数据组件：`mysql:8.4.6`（`sha256:869218921e61…`）、`mongo:7.0.23`（`sha256:228dfdc4e3ee…`）、`redis:7.4.5-alpine`（`sha256:bb186d083732…`）、`prom/prometheus:v2.55.1`。每个发布目录生成了 `SHA256SUMS`。

## 演练顺序与结果

| 时间 | 步骤 | 结果 |
|---|---|---|
| 21:40 | hotfix6 空库启动，写入基准数据：2 名旧会员（一名用邮箱格式手机号、一名用手机号）、3 篇帖子（含 1 篇草稿）、1 张上传图片、1 条 Mongo 聊天记录 | 两名旧会员均可经图形验证码登录；公开列表显示 2 篇公开帖、草稿不显示；详情、分类、`/travel/`、`/travel-admin/` 均 200 |
| 21:40:59 | **恢复点 1**：升级前冷备 `lyw-backup-pre-upgrade-20261215214059` | 停写 31.4 秒，MySQL、Mongo 均以退出码 0 正常停止、无 OOM；密文 522.6 MB |
| 21:50 | 切换到 candidate，按文件名顺序执行全部 18 个迁移（显式 apply 标志），再执行一遍验证可重复 | 见下文“迁移”；最终全部成功，第二遍执行后结构校验和不变 |
| 21:54 | candidate 验证 | 旧邮箱会员经新身份接口登录成功；手机号会员返回 401（需绑定邮箱，符合迁移设计）；帖子完整；`/business/lyw/actuator/*` 在边缘返回 404；新建 1 段行程 |
| 21:55 | **回滚**到 hotfix6（切换 `current`、重建应用容器，不回滚数据库） | 32.5 秒后入口可用。hotfix6 能在新结构上启动、浏览帖子、手机号会员可登录并发帖；**在新版本登录过的旧会员无法再登录**（见发现 2） |
| 21:57 | **再次前滚**到 candidate | 39.9 秒后入口可用；回滚期间在 hotfix6 写入的帖子、升级后创建的行程都在 |
| 21:59:07 | **恢复点 2**：candidate 冷备 `lyw-backup-candidate-final-20261215215907` | 停写 28.8 秒，两库正常停止；密文 528.2 MB |
| 21:59:58 | 隔离恢复（独立 Compose 项目、无固定容器名、不接 Dify 网络、全新 Redis、新签名密钥） | 见下表 |

### 隔离恢复校验

| 项 | 备份前基准 | 恢复后 |
|---|---:|---:|
| MySQL 业务表 | 44 | 44 |
| 全部表行数合计 | 30 | 30（逐表比较无差异） |
| Mongo `chat_messages` 记录 | 1 | 1 |
| 上传文件数 / 内容摘要 | 2 / `22d76cfb…` | 2 / 一致 |
| `post_image` 孤儿行 | — | 0 |
| 未撤销的刷新会话 / 未使用的一次性链接 | 6 / 0 | 执行全局失效后 0 / 0 |

- 恢复前在源环境取得的访问凭据：源环境仍返回 200，恢复环境返回 401（恢复环境使用新签名密钥，未恢复旧 JWT 密钥）；无 Cookie 刷新返回 401。
- 恢复后旅程：旧会员登录、读取本人行程（升级后创建的行程存在）、公开帖子列表与详情均通过；手机号会员仍需绑定邮箱。
- 解密与解包 3.6 秒，数据库就绪 11.6 秒，后端就绪 26.0 秒，加上验证约 28 秒。

### RPO / RTO

- **RPO**：恢复结果与停写时采集的基准完全一致，即相对备份时点没有丢失数据。实际 RPO 等于两次成功备份的间隔；按手册第 0 阶段目标需每天至少一份经验证的异地密文（≤ 24 小时），**备份调度和异地副本仍未建立**。
- **RTO（本机实测）**：备份停写 28.8 秒；从开始恢复到后端可用 26.0 秒（528 MB 密文、本机磁盘）。不含异地下载、人员响应和 Dify 边缘配置，**不能当作生产承诺**。
- **部署回滚**：hotfix6 ↔ candidate 每次切换 32–40 秒（含容器重建和健康检查），不含镜像构建。

## 迁移

- 在仓库式一次性 MySQL 上以 hotfix6 结构为起点做了两次干净的单遍迁移（空库一次、带上述旧会员和帖子一次）：18 个文件全部成功，结果与 candidate 的 `travel_share.sql` 在列级完全一致（51 张表，`information_schema.columns` 无差异）。邮箱格式手机号的会员变为 `ACTIVE`，手机号会员变为 `EMAIL_BINDING_REQUIRED`，旧凭据标记为 `LEGACY_DOUBLE_MD5`。
- 演练栈中第一次就地迁移失败（`ERROR 1824 … referenced table 'itinerary_expense'`），重跑后成功。当时 candidate 后端已在未迁移的库上启动，且演练脚本的首次调用吞掉了 MySQL 错误输出，根因没有完全隔离。**生产升级必须先停止应用、再迁移、最后启动新版本**，迁移输出要逐文件保存。

## 发现

1. **（已修复）Windows 构建的发布无法启动前端。** 本机 `core.autocrlf=true` 且仓库没有 `.gitattributes`，`deploy/frontend/40-runtime-config.sh` 以 CRLF 进入镜像，`lyw-frontend` 反复重启（`not found`，退出码 127）。部署设计要求在本机构建发布；hotfix6 没有这个脚本，不受影响，但 master 的首次发布会出现这个问题。本分支新增 `.gitattributes`（`*.sh text eol=lf`）和 `tests/scripts/test_shell_line_endings.py`。
2. **（未修复，阻断“无损回滚”）新版本登录会让旧版本无法再登录该会员。** 旧会员在 candidate 首次登录时凭据升级为 BCrypt，并清空 `member.password`；回滚到 hotfix6 后该会员登录返回“系统出现异常”。在 master 上线后的回滚窗口内，凡已在新版本登录过的会员都会被锁在旧版本外。可选处理：在确认不再回滚前保留旧凭据列、上线前明确“回滚后需重置密码”，或接受这一限制。需要产品决定，本分支未改动。
3. **（风险）回滚期间写入的帖子绕过新版审核。** hotfix6 在新结构上发布的帖子，前滚后直接出现在公开列表中，没有对应审核记录。若回滚窗口内允许发帖，前滚后需要补审或暂停发帖。
4. **（演练环境问题，非产品缺陷）** 数据目录必须按 `scripts/deploy/prepare_server.sh` 预先创建并设置属主，否则 Prometheus 因 `/prometheus` 不可写而崩溃；演练改为同样设置属主后正常。
5. hotfix6 的边缘配置没有屏蔽 `/business/lyw/actuator/`，但 hotfix6 不含 Actuator，这些路径只返回通用错误 JSON，没有暴露信息。candidate 的边缘规则返回 404。

## 与手册的差异

- 手册示例在主机上以 root 直接 `tar` 数据目录。演练没有 sudo，改用一次性 `alpine` 容器只读挂载数据目录后打包，主机侧用 `age` 加密，管道失败则不生成密文，效果相同。
- `age` 1.1.1 取自 Ubuntu 官方仓库的签名软件包（`apt-get download` 后解包，未安装到系统）。
- 解密直接通过管道送入 `tar`，没有落地明文 tar 包；认证失败时不会生成完整明文包。
- 异地复制没有执行（演练只在本机），密钥与密文在同一台机器上，只用于演练。

## 清理

演练结束后按标签核对并删除演练容器、`dify_default` 演练网络、演练根目录（含两份密文、恢复目录和随机秘密）及本机构建产物目录；回查结果见本分支的交付报告。演练用的驱动脚本没有进入仓库。
