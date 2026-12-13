# 后端模块边界

依据 [项目设计](../../doc/PROJECT_DESIGN.md) 第 2、3、5–9 节。以下为待实现的 Java 包，统一位于一个 Maven 工程内，运行一个 Spring Boot 进程。编号用于[提交日期表](../../doc/GIT_SCHEDULE.md)。

| 模块 | 包 | 数据写入职责 | 对其他模块的约束 |
|---|---|---|---|
| B01 工程基础 | common、config | 公共实体、时间转换、数据库迁移配置 | 不引用业务包。各模块的表变更随模块提交。 |
| B02 管理身份 | security、admin | 管理员、角色、会话、全局设置 | 对外提供权限校验。普通用户查询不创建账户。 |
| B03 地理与考试目录 | geography、exam.catalog | 国家、城市、别名、考点、品牌、类型与等级 | 返回标准 ID。未知城市交审核，不静默新建。 |
| B04 考试与查询 | exam | 正式场次、报名窗口、来源关联、变更与归档 | 统一管理手工和自动发布。查询仅使用已发布信息。 |
| B05 来源配置 | datasource | 模板、来源权限、生效快照、草稿和验证范围 | 对外提供已批准的配置版本。修改草稿不影响正式任务。 |
| B06 调度与访问 | collector | 调度、请求预占、URL 去重、冷却及恢复 | 唯一外部采集入口。在线测试、重试与手动采集共享限频。 |
| B07 解析与暂存 | parser、collector.staging | 国家过滤、标准化、批次及暂存行 | 解析器只处理传入内容，不自行联网，不直接写正式场次。 |
| B08 审核 | review | 异常检测、首审、待办及版本校验 | 确认后调用 B04 发布。业务变更与任务完成同事务提交。 |
| B09 运维 | audit、admin.dashboard | 日志、清理及后台统计 | 业务模块通过审计接口记录事件。统计只读，清理先核实引用和保留条件。 |
| B10 真实接入 | datasource.adapter.ielts、datasource.adapter.goethe | 分品牌维护已核实模板及适配规则 | 复用 B05–B08，不硬编码国家，不写入模拟场次。 |

## 交付检查

- 每个模块只提交本次业务代码、对应迁移和测试。新增迁移采用未使用的版本号，已应用脚本不改写。
- B04 查询测试要验证多来源和多窗口不会增加场次总数。B06–B08 用隔离样本验证并发预占、失败保护和事务恢复。
- B10 分品牌验收。记录实际访问范围、在线测试及首批确认结果。未取得可用真实信息时保留待验证状态。

## B01 构建与验证

使用 JDK 21，在当前目录运行 `./mvnw clean package`。Windows 使用 `mvnw.cmd`。当前构建基线为 Spring Boot 4.1.0、MyBatis-Plus 3.5.18。首次启动前由部署者提供独立的空 MySQL 数据库及具有迁移权限的账户。

通过 IDE 运行配置或进程环境设置 `.env.example` 中的三个变量。URL 使用 JDBC MySQL 格式，连接信息由部署者填写。Spring Boot 不自动读取 .env 文件。不要提交本地密码或在命令参数中传入密码。

- 本地运行使用 `./mvnw spring-boot:run`。Flyway 负责表结构与系统参数，默认无启用国家或采集任务。
- 仅在专用空测试库上设置 `EXAMTRACKER_TEST_DB=true` 后执行 `./mvnw clean verify`。集成测试会执行迁移，验证 MySQL 会话时区、默认配置及重复迁移。未显式启用时跳过数据库测试。

## B02 管理员与会话

首次启动还需通过环境变量提供 `SUPER_ADMIN_USERNAME` 和 `SUPER_ADMIN_PASSWORD`。初始用户名限 1–64 位英文字母、数字、点、下划线或短横线。密码暂定至少 12 个字符且 UTF-8 编码不超过 72 字节。已存在超级管理员时不覆盖，初始化完成后可移除这两个变量。运行期间仍须提供数据库连接变量。

以下路径相对于 `/api/v1`。会话 Cookie 为 Secure、HttpOnly、SameSite=Lax，空闲超时 30 分钟。请通过 HTTPS 使用浏览器会话。登录及退出用 POST，修改操作均需 CSRF 头。客户端先 GET `/auth/csrf`，保存会话并按返回的 headerName、token 发送请求，登录或注销后重新获取令牌。

| 请求 | 参数及用途 |
|---|---|
| POST /auth/login | 表单 username、password。成功 204，凭证错误 401。 |
| GET /auth/me | 当前管理员及 mustChangePassword。 |
| POST /auth/password | JSON currentPassword、newPassword。变更后重新登录。 |
| POST /auth/logout | 退出当前会话。 |
| GET /admin/accounts | 超级管理员列出账户，不返回密码哈希。 |
| POST /admin/accounts | JSON username、password，创建必须改密的普通管理员。 |
| PATCH /admin/accounts/{id} | JSON version、enabled，启用或禁用普通管理员。 |
| POST /admin/accounts/{id}/reset | JSON version、temporaryPassword，重置普通管理员密码。 |

普通管理员被禁用或密码被修改后，原会话在下次请求时被拒绝。超级管理员恢复密码时，在持有数据库配置的交互终端执行 `java -jar target/examtracker-0.1.0-SNAPSHOT.jar --reset-super-password`，按提示输入两次临时密码。此命令不监听 Web 端口。操作完成后重新登录改密。

集成测试须使用独立测试库，提供上述初始化变量并保留相同的测试密码用于重复验证。禁止将测试指向已有业务库。
