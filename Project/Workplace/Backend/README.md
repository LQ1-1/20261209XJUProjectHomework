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
| B10 真实接入 | datasource.adapter、templates/datasource | 分品牌维护已核实模板及适配规则 | 复用 B05–B08，按国家和考试类型匹配，不写入模拟场次。 |

## 交付检查

- 每个模块只提交本次业务代码、对应迁移和测试。新增迁移采用未使用的版本号，已应用脚本不改写。
- B04 查询测试要验证多来源和多窗口不会增加场次总数。B06–B08 用隔离样本验证并发预占、失败保护和事务恢复。
- B10 分品牌验收。记录实际访问范围、在线测试及首批确认结果。未取得可用真实信息时保留待验证状态。

## B01 构建与验证

使用 JDK 21，在当前目录运行 `./mvnw clean package`。Windows 使用 `mvnw.cmd`。当前构建基线为 Spring Boot 4.1.0、MyBatis-Plus 3.5.18。首次启动前由部署者提供独立的空 MySQL 数据库及具有迁移权限的账户。

通过 IDE 运行配置或进程环境设置 `.env.example` 中的三个变量。URL 使用 JDBC MySQL 格式，连接信息由部署者填写。Spring Boot 不自动读取 .env 文件。不要提交本地密码或在命令参数中传入密码。

- 本地运行使用 `./mvnw spring-boot:run`。Flyway 负责表结构与系统参数，默认无启用国家或采集任务。
- 仅在专用空测试库上设置 `EXAMTRACKER_TEST_DB=true` 后执行 `./mvnw clean verify`。集成测试会执行迁移，验证 MySQL 会话时区、默认配置及重复迁移。未显式启用时跳过数据库测试。

### 仅限已手工导入 V1–V6 的本地库

全新空库直接启动后端，由 Flyway 执行迁移。若已在本机 `examtracker` 库手工完整执行过 V1–V6，且没有 `flyway_schema_history`，先备份并停止后端，再用 MySQL 客户端在同一连接里完整执行 [baseline-flyway-v6.sql](scripts/baseline-flyway-v6.sql)。脚本位于自动迁移目录之外。

- 成功时历史表中有一条 `version=6`、`type=BASELINE`、`success=1` 的记录。后续直接启动后端，Flyway 从高于 V6 的迁移继续。
- `SKIPPED_HISTORY_EXISTS` 表示历史表已存在，脚本未修改它。若历史有异常，请先检查原记录。
- `STOP_CHECK_V1_TO_V6` 表示检查未通过，未建立基线。核对导入的版本及结果。脚本检查表与视图的列名、顺序和基础数据数量，不能证明所有字段类型、约束及数据内容一致。自行改过结构的库应先对照原始迁移核实。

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

## B03 地理目录

V3 以 JDK 21 的 ISO 国家代码及中、英、德显示名称初始化 249 条地区字典。当地名称可补录，缺省按 D072 回退。字典的 enabled 控制地理选项可见性，不授权或触发采集。空库不生成城市、别名和考点。

管理路径前缀为 `/api/v1/admin/geography`，两级管理员均可维护。公开只读路径前缀为 `/api/v1/public/geography`，只返回父级和自身均可用的记录，单独查询国家或城市时，显示语言由 Accept-Language 确定。

| 相对路径 | 方法与参数 |
|---|---|
| /filters | 仅公开 GET，返回 countries、cities、centers。国家和城市提供 names，城市附 countryId、aliases，中心附 cityId 和官方名称。支持无父级条件的多选和别名检索，不包含管理字段。|
| /countries | GET 全部地区。管理员 PUT /countries/{id} 可修改 names、enabled，保留标准代码。 |
| /cities | GET 必传 countryId，可选 name 精确匹配名称或别名。管理员 POST 新增，PUT /cities/{id} 更新，字段 countryId、names、timezone、enabled。 |
| /centers | GET 必传 cityId。管理员 POST 新增，PUT /centers/{id} 更新，字段 cityId、name、officialUrl（可空）、timezone、enabled。官网仅作为文字地址维护，不触发网络访问。 |
| /cities/{cityId}/aliases | 管理端 GET 别名、POST 提交 name，DELETE /cities/{cityId}/aliases/{id} 删除。 |

names 对象包含 zh、en、de、local，en 必填作为最终回退。时区使用 IANA 名称。POST 不提供 version，PUT 提交完整字段及当前 version，并发过期返回 409。已建城市和考点不能直接更换上级。
地理解析入口为 GeographyService.resolve。只有调用方确认官方未公布城市时才可传 officiallyOmitted=true。REVIEW_REQUIRED 表示后续采集与审核模块须暂存该行并创建待办，解析过程不写入目录。

## B03 考试目录

V4 初始化 184 条语言字典（JDK 21 两字母代码去除重复旧码）、六个考试品牌及首批类型。参考 [IELTS 官方类型说明](https://www.ielts.org/take-a-test/test-types) 与 [Goethe 官方考试规则](https://www.goethe.de/resources/files/pdf343/pruefungsordnung-2025.pdf#page=4)。IELTS Academic 与 IELTS General Training 不关联等级，Goethe-Zertifikat 关联 A1 至 C2。其余品牌仅预留字典。类型与等级通过 exam_type_level 多对多关联，允许复用同一等级 ID。

- 匿名 GET `/api/v1/public/catalog` 获取可用的 languages、brands、types、levels。返回的字典不代表实际场次或采集范围。可用类型须满足品牌和语言均启用，且未配置等级或至少一个关联等级可用。
- 两级管理员 GET `/api/v1/admin/catalog` 可查看全部字典。下表的管理路径均相对于该地址。
- POST 创建不带 version。PUT 完整替换需带当前 version。缺失上级返回 404，重复名称或版本过期返回 409。写操作要求登录和 CSRF 令牌，操作日志与目录更新同事务提交。

| 路径 | 方法与字段 |
|---|---|
| /languages/{id} | PUT names、enabled、version。语言代码固定。 |
| /brands、/levels | POST name、enabled，PUT 追加 /{id} 并带 version。 |
| /types | POST brandId、languageId、name、levelIds、enabled，PUT 追加 /{id} 并带 version。levelIds 为空数组表示不设等级。 |

后续场次写入应调用 `CatalogService.validateSelection(typeId, levelId)` 核实类型和等级。分面数量在 B04 按真实场次计算。B03 不访问考试网站，不创建场次、来源或采集任务。

## B04 场次与报名维护

两级管理员均可操作 `/api/v1/admin/exams`。POST 新增，GET /{id} 读取，PUT /{id} 用完整 data 和原 version 更新，GET /{id}/history 倒序返回版本与内容快照。通过 B02 会话和 CSRF 校验。保存即表示管理员已核实所填官方来源及适用范围。此处仅登记引用，绝不启用网络采集。

- 字典关联使用 typeId、levelId、countryId、cityId、centerId。全国安排明确填 timezone，城市或中心优先使用登记的 IANA 时区。创建时 status 为 SCHEDULED。examDateStart 必填，单日 examDateEnd 可空。published 控制展示。sourceUrls 至少一个 HTTP(S) 来源。改期保留 ID 并明确提交 RESCHEDULED。延期或取消保留原日期用于历史与归档。已归档场次改期须新建。
- parentSessionId 可选，创建子场次时指向相同考试、等级、国家和日期的更大地理范围。管理详情只列本级 windows。slotKey 为批次和渠道的稳定键，label 为显示名称。仅官方明确允许时将 inheritable 设为 true。子项同键整体覆盖。openingMode 为 FIXED_DATE 时填 startDate，startTime、timezone 按已知精度提供。method 和 address 分别表示报名方式和地址，未知地址填 null。无批次时提交空数组。
- 已有明确考点的相同场次允许追加互补来源与批次。疑似重复但考点不明、同键报名内容冲突及过期版本返回 409，由管理员核对。PUT 移除窗口采用逻辑删除，保存版本快照。管理员更新完整 data 时视为重新核实提交的来源。

## B04 查询、分面与归档

`GET /api/v1/public/exams` 公开查询已发布场次。可见子场次替代父级卡片。管理员登录后可用 `GET /api/v1/admin/exams` 查看包括未发布及父级在内的场次。录入每个报名窗口时必须明确传入布尔值 `inheritable`，未经确认填 false。

- 多选参数 languageIds、brandIds、typeIds、levelIds、countryIds、cityIds、centerIds、statuses 用逗号分隔。同一维度取并集，不同维度取交集。公开接口 facets 返回忽略当前维度选择后的场次数，缺失项按 0 处理。
- examFrom、examTo 与考试日期区间相交即可。registrationFrom、registrationTo 要求至少一个报名开始日落入区间。日期均为 YYYY-MM-DD，包含边界，可单独或组合使用。items 中每项包含 exam、完整 windows 和 sources。windows 的 matched 标识命中批次，inherited 标识继承批次。
- sort 默认 EXAM_ASC，还支持 EXAM_DESC、REGISTRATION_ASC、REGISTRATION_DESC、UPDATED_DESC。报名排序按全部有效批次的最早已知日期，未知排最后。page 从 1 开始，size 可选 10、20（默认）、50、100。
- scope 默认 CURRENT，公开查询默认显示正常及已改期场次，可显式传 statuses。考试结束日的当地次日零点起自动计为历史，查询时直接比较 archiveAt。HISTORY 仅查历史，ALL 同时查询当前与历史。freshness 取 FRESH、STALE 或 ARCHIVED。

## B05 来源与授权

后端启动时由 Flyway 自动应用 [V7 迁移](src/main/resources/db/migration/V7__source_configuration.sql)。已有 V6 基线的数据库直接启动新版后端即可，不要再次执行基线或手工导入 V7。迁移不会启用国家、创建采集计划数据或向外站发送请求。可用以下只读语句核对升级结果，版本 7 的 success 应为 1。

```sql
SELECT version, type, success FROM flyway_schema_history ORDER BY installed_rank;
```

### 管理接口

两级管理员共用 `/api/v1/admin/sources`，沿用 B02 的会话与 CSRF。请求对象见 [SourceData.java](src/main/java/com/examtracker/datasource/SourceData.java)。组合和来源各自持有 version。出现 409 时重新读取当前配置，检查版本、授权、周期和在线验证结果。

| 相对路径 | 用法 |
|---|---|
| GET、PUT /scopes | 列表或保存国家与考试类型组合。ScopeInput 首次省略 version，后续带组合版本。intervalDays 默认 7，最短 1 天，同时满足来源更严格的间隔。 |
| GET /templates | 按 countryId 和 typeId 匹配可用模板。空列表时可新增自定义来源。 |
| GET /template-updates | 列出可升级且未忽略的已发布模板。 |
| GET、POST 根路径 | 按 scopeId 列出配置，或提交 Create 创建一份草稿。sourceUrl 是稳定的官方引用地址，requestUrl 是实际待审请求地址，含业务查询参数。 |
| GET /{id} | 同时返回生效配置、草稿、模板默认值、权限依据、首审范围状态及当前版本。 |
| PUT、DELETE /{id}/draft | 提交 Edit 保存完整草稿，或带查询参数 version 放弃草稿。每个来源在同一组合中仅有一份草稿。 |
| POST /{id}/ignore | 提交 version 和 templateVersion，仅忽略指定升级提示。 |
| POST /{id}/review | 提交 Review。逐项确认访问、提取、存储、对外展示，填写依据、限制、最小间隔天数与可选 UTC 到期时间。 |
| POST /{id}/revoke | 提交 version，撤销授权、停用来源并清除测试凭据。 |
| POST /{id}/publish | 提交 version。通过授权和在线测试检查后，事务内替换生效快照并登记验证范围。首次发布后仍须显式启用。 |
| PATCH /{id} | 提交 version 和 enabled。启用前重新校验，停用不清除冷却记录。 |

### 模板与发布边界

- YAML 模板放在 `src/main/resources/templates/datasource/{品牌}/` 下。每份包含唯一 id、正整数 version、国家代码 countries、考试类型名称 examTypes 和 defaults。结构参考[仅测试使用的模板](src/test/resources/templates/datasource/test/fixture.yaml)。新加坡候选模板见 [B10](#b10-来源接入核对)。模板不附带授权。
- 草稿指定 templateId 和 templateVersion 时，custom 按字段覆盖模板，rules 按键合并。custom 为空恢复该版本默认值。不选模板时 custom 直接提供完整请求地址、国家过滤规则、解析格式、映射规则、日期格式及可选时区。启动只比较版本。查看新版默认值后，管理员可保留现有配置、忽略、恢复默认或将覆盖项随新版保存为草稿。
- 修改名称或备注保持测试结果。修改解析规则、时区或日期格式要重测，修改请求地址、参数或国家过滤还要重审。权限收紧可立即暂停同一目标。组合停用会隐藏对应场次，重新启用后需更新核验。普通人工引用独立于采集授权。
- [SourceService](src/main/java/com/examtracker/datasource/SourceService.java) 的 onlineTest、completeOnlineTest、active 仅供后端调用。B06 在请求前复核授权并预占访问资格，B07 负责解析。客户端不能通过 HTTP 写入测试结果。未取得真实在线验证时无法发布。隔离测试通过内部接口验证状态流转。
- 明确无记录进入 PENDING_FIRST_RECORD，首次有效记录进入 PENDING_REVIEW。B08 审核通过前自动场次不会出现在公开查询。自动来源引用必须关联相同来源、国家和生效配置哈希的已批准 verification_id。

## B06 集中采集与调度

启动时 Flyway 应用 [V8 迁移](src/main/resources/db/migration/V8__collection_dispatch.sql)。已登记 V6 基线的库会先执行 V7，再执行 V8。已有 V7 的库只需继续启动新版后端。不要手动重复导入脚本。V8 不预置来源、授权或业务样本。已有启用计划从迁移时刻后的下一个周期开始。

**当前运行边界**　B07 已接入 [CollectionProcessor](src/main/java/com/examtracker/collector/CollectionProcessor.java)。正常启动会检查本地计划，已启用且获授权的来源可发出真实请求。没有启用计划时不进行周期采集。可用 `EXAMTRACKER_COLLECTION_ENABLED=false` 暂停调度器和在线触发，此时可查状态，触发接口返回 503，仍可手动预览。测试使用隔离库和内存传输层。

### 管理接口

路径相对于 `/api/v1/admin/sources/{id}/dispatch`，id 是来源计划 ID。沿用管理员会话，POST 需 CSRF。时间使用 UTC。

| 请求 | 行为 |
|---|---|
| GET 根路径 | 返回 processorReady 及 state。schedule 包含计划时间、连续失败次数及暂停原因。collection 和 onlineTest 分别按生效地址和草稿地址显示共享访问记录，包含 lastAttemptAt、lastSuccessAt、nextAllowedAt、lastHttpStatus。尚无记录时为 null。recent 最多 20 条任务。 |
| POST /ONLINE_TEST | 以 JSON 提交当前计划版本，例如 `{"version":3}`。使用已审核的当前草稿。 |
| POST /COLLECTION | 同样提交 version，使用已启用的生效配置。 |

处理器就绪后，排队或合并返回 202 和任务信息。版本或权限失效返回 409。网址仍在冷却且无法合并时返回 429。再次 GET 可核对执行状态。任务的 requestId 相同表示共用一次访问。管理员核实暂停原因并修正配置或权限后，可显式重新启用计划，冷却仍保留。

### 执行与恢复

- 首版使用单个后端进程。启动时读取 V1 的 `collection.*` 参数。默认每 60 秒检查本地计划，并发 3（1–10），等待队列 100。工作线程从 MySQL 挑选任务，线程池满时未预占任务仍留在库中。在线测试和手动采集优先，其次首次启用，再次为周期和重试。等待满一小时按最高优先级排序。
- [RequestGate](src/main/java/com/examtracker/collector/RequestGate.java) 在短事务内同时取得任务、主机和网址的访问资格。提交后才发出请求。规范化仅用于限频，查询参数保持原顺序。共享请求取更长的最低间隔，同一主机同时只发一次请求，间隔至少 10 秒。停启、失败、中断均保留网址冷却。
- [Chrome 采集](src/main/java/com/examtracker/collector/ChromeTransport.java)统一处理所有来源的在线测试、立即采集、定时任务和分页请求。每次实际请求使用 [Playwright Java 和本机 Chrome](src/main/java/com/examtracker/collector/ChromeDocument.java)。同一授权、限频和 2 MiB 正文限制仍然有效，禁止自动跟随重定向和切换客户端。
- HTTP 429 和临时错误至少等待 24 小时，并遵守更长的 Retry-After。连续三次临时错误、拒绝访问或结构异常会暂停对应正式计划。停用、撤权或草稿测试许可过期后停止分发。仅编辑草稿不影响仍获准的生效配置。
- 重启时跳过已错过的周期，不补发请求。中断任务保留阶段和原因。STAGING、VALIDATING、PUBLISHING 等后期阶段分别标记待检查批次、待核实本地恢复或待核实事务。B07 对完整且仍获准的本地验证结果做恢复，无法确认完整性的批次隔离。B08 根据已提交的批次处理结果核验发布事务。
- 解析器仅处理传入内容，写入暂存、校验或发布前应在对应事务内调用 checkpoint.enter 复核许可。在线测试由调度器按原许可回写，解析器不得自行联网或把 HTTP 200 直接当成成功。

按 B01 使用专用空测试库运行 `./mvnw clean verify`。[调度测试](src/test/java/com/examtracker/collector/DispatchTest.java) 包含跨线程真实事务，测试时不要并行运行其他使用同一库的进程。

## B07 HTML、JSON 解析与暂存

启动时 Flyway 自动执行 [V9 迁移](src/main/resources/db/migration/V9__collection_staging.sql)。已有 V6 基线的库会顺序应用 V7、V8、V9。V8 库只需应用 V9，不重复运行基线脚本。迁移只建立批次、暂存表和待审核批次视图，不生成场次或启用来源。

### 配置 rules

[解析器](src/main/java/com/examtracker/parser/ScheduleParser.java) 读取 UTF-8 响应，整批最多 2 MiB。countryFilter 设为本组合的两位国家代码，format 为 HTML、JSON 或 ADAPTER，datePattern 使用 Java 日期格式，例如 `uuuu-MM-dd`。以下均为规则写法，使用时应根据已获准的目标页面调整。

| 键 | HTML 示例 | JSON 示例 | 约定 |
|---|---|---|---|
| rows | `.exam` | `data.items` | 必填。相对于文档定位全部场次行。JSON 要求数组。 |
| country、examName | `::attr(data-country)`、`h3` | `country`、`name` | 必填。先比较国家，再精确匹配考试类型名称。其他国家不提取城市和报名字段。 |
| date、dateEnd | `time::attr(datetime)`、`.end` | `start`、`end` | date 必填。截止列仅指考试结束日。禁止配置报名截止字段。 |
| total、complete | `.result-count`、`#complete` | `count`、`complete` | total 是过滤前行数。非空页面须能校验 total 或完整标记 complete，已配置的条件须全部成立。 |
| empty、next、blocked | `.no-results`、`a.next`、`.challenge` | `empty`、`hasMore`、`blocked` | 空列表需明确 empty 或 total 为 0。单页模式遇到下一页标记、任意模式遇到访问挑战均拒绝通过。 |
| city、cityOmitted、center、level、status | `.city`、`.national`、`.venue`、`.level`、`.status` | 同名键 | 城市未公布须有明确标记。未知城市、等级不匹配、状态变化等留待核实。 |
| windows | `.window` | `registrations` | 每个报名窗口单独映射。只有一组报名信息时可省略此键并直接在场次行映射。 |

- HTML 用结构化 CSS 选择器，不使用带括号的伪类。取属性时追加 `::attr(href)`，省略选择器表示当前元素。单字段应只命中一个元素。JSON 使用点分路径、JSON Pointer 或 `$` 表示当前节点。标记在 HTML 中按元素存在判断，在 JSON 中取布尔值。
- 每个窗口可映射 slotKey、label、openingMode、startDate、startTime、timezone、method、address。枚举与 [SessionData](src/main/java/com/examtracker/exam/session/SessionData.java) 一致。批次识别键或说明缺失时需审核。时刻仅接受 HH:mm，时区优先用原文，其次用经过核实的来源默认值。相对报名地址按请求网址解析，新域名需审核。
- 整批上限 2000 行，每场至多 100 个窗口，目标窗口合计至多 5000 个。解析器不联网。未确认完整、无法判断国家、结构错误和全部考试日期不可用均不能通过在线验证。明确没有目标记录时可返回 CONFIRMED_EMPTY。非空在线测试至少要有一条有效记录。

### 分组和分页

- [分组解析](src/main/java/com/examtracker/parser/GroupedScheduleAdapter.java)使用 `format=ADAPTER`，规则 `adapterFormat` 取 HTML 或 JSON。`groups` 定位分组，`rows` 相对组定位日期行。读取共享标题用 `group:h3` 或 `group:name`，考试日期 `date` 仍取当前行。空组、嵌套导致的重复归属或多义标题无法通过。
- [按页码采集](src/main/java/com/examtracker/datasource/PagePolicy.java)默认关闭。启用时在 rules 同时提供字符串 `pageParam`、`maxPages`（2–10）、`pageNumber` 和 `pageCount`。例如请求地址以 `?country=SG&page=1` 结尾，参数名设为 `page`，两个路径分别指向当前页码和总页数。仅修改末尾页码，不访问页面内提供的下一页链接。访问范围包含页码参数及上限，变更需重新审核。
- 每页都要有过滤前的本页 `total` 或完整标志 `complete`。可选 `next` 必须与总页数一致。检查连续页码、相同总页数及整批上限。分页时每个网址单独预占冷却，同主机在事务外等待访问间隔。每个计划独立复核许可和页数上限。不完整批次不能写入已验证缓存或用于缺失检测。见[分页测试](src/test/java/com/examtracker/collector/PagedCollectionTest.java)。

### 样本与正式数据

两级管理员使用 `/api/v1/admin/sources/{id}/sample`，沿用会话和 CSRF。POST 带查询参数 version，对应保存后的草稿版本。响应包含完整性、异常原因、行数、有效数和前 50 条标准化记录。

| 请求 | 行为 |
|---|---|
| POST 根路径 | 直接提交文本或文件字节。支持 text/plain、text/html、application/json、application/octet-stream。仅内存预览，不需要线上权限，不写入验证凭据。 |
| POST /reparse | 使用当前规则重跑同一目标的手动样本。 |
| POST /online-preview | 重新核对草稿及在线许可后预览已通过在线测试的缓存。不会发起新请求。 |
| DELETE 根路径 | 清除本计划手动及在线样本。 |

分页草稿可一次上传多份原文。以 `application/octet-stream` 顺序拼接各页，查询参数如 `pageSizes=351,227` 给出每页字节数。总和须与正文长度一致，不传文件名。省略此参数表示单份原文。

手动和在线缓存各保留最多 16 个计划，30 分钟失效，重启即清空。过期或无匹配样本返回 404。首次正式任务可消费同计划、配置哈希、组合版本与许可的在线缓存一次，重新运行解析及暂存。缓存命中时 requestId 为空，外站访问时钟保持原值。在线测试入口仍为 B06 的 POST /dispatch/ONLINE_TEST。

[BatchWriter](src/main/java/com/examtracker/collector/staging/BatchWriter.java) 在同一事务内写入 collection_batch 和 exam_staging，并核对行数。未知城市不会写入字典。暂存只保留选定的标准化字段和问题代码。reviewable_batch 仅包含任务成功且完整的批次，异常行仍需单独审核。B08 处理前还须复核生效授权、批次和配置版本。B07 不写入正式场次，不执行首审或自动发布。

验证方式见 B01。[解析及预览测试](src/test/java/com/examtracker/ScheduleParserTest.java)与[调度及暂存测试](src/test/java/com/examtracker/collector/DispatchTest.java)均使用专用测试数据库。

## B08 首审、异常处理与正式发布

启动后端时 Flyway 自动应用 [V10 迁移](src/main/resources/db/migration/V10__review_and_publication.sql)。已登记 V6 基线的库会顺序应用 V7–V10。已升级到 V9 时只执行 V10。无需重复导入 SQL。升级后系统会扫描尚未处理的完整批次，原有配置、授权与网络访问限制仍然有效。

### 审核接口

两级管理员共用 `/api/v1/admin/reviews`，沿用 B02 登录会话和 CSRF。没有任务认领步骤。请求与响应字段见 [ReviewData](src/main/java/com/examtracker/review/ReviewData.java)。

| 请求 | 用法 |
|---|---|
| GET 根路径 | status 默认 PENDING，可选 COMPLETED、CANCELLED。kind 可选。page 从 1 开始，size 默认 20，最大 100。返回按更新时间倒序排列的任务数组。 |
| GET /{id} | 查看 task、来源批次 batch、标准化记录 rows、已有场次 current 及批量缺失的场次 ID。手工复核没有采集批次。 |
| POST /{id}/decision | JSON 必填 version、businessVersion、action。两项版本均使用最新预览的 task 字段。提交成功返回已完成任务。409 时请刷新并重新核对。 |

例如，管理员已核实某次全国安排的归档时区为 Europe/Berlin，且预览中的两个版本分别为 0 和 1，此时可提交以下首审决定。归档时区独立于报名时区。

```json
{"version":0,"businessVersion":1,"action":"APPROVE","archiveTimezone":"Europe/Berlin"}
```

| kind | 处理方式 |
|---|---|
| FIRST_BATCH | APPROVE 确认验证范围并处理有效行，含全国记录时须提供经核实的 archiveTimezone。REJECT 拒绝整批。未确认前不公开。 |
| BULK_MISSING | APPROVE 允许按逐场规则处理本批缺失和变化。REJECT 保持原记录。 |
| ANOMALY、CONFLICT | REJECT 保留原值。CORRECT 在 correction 中提交经核实的完整 B04 Input。来源须仅填 batch.url，国家和类型须与批次一致。涉及已有场次时带上该场次版本。有效的人工记录冲突或报名冲突可用 APPROVE 接受来稿。其他异常须逐项修正。 |
| MISSING | APPROVE 表示已确认仍有此场次，清零该来源缺失次数。REJECT 表示暂停该来源的展示，保留场次历史。 |
| MANUAL_CHECK | APPROVE 确认原信息，CORRECT 提交完整 B04 Input，DEFER 暂无法确认并保留原核验时间。 |

疑似改期时不按相似度自动合并。经核实属于同一来源范围内的原场次后，可在 ANOMALY 的 CORRECT 请求中另填 targetSessionId，使用原场次版本和 RESCHEDULED 状态。历史场次不会被自动恢复。

### 运行与恢复

- [ReviewIntake](src/main/java/com/examtracker/review/ReviewIntake.java) 在采集事务成功后接收批次。启动时和每分钟检查本地遗留任务。NEW 批次可以重试，APPLIED 批次不重复发布。任务完成、审核决定、正式记录、来源引用和变更历史在同一事务提交。审核过程不访问外站。
- 首审只保留最新完整且有有效记录的批次。相同内容沿用任务版本，变化后旧提交返回 409。没有有效记录时继续等待。批量确认跳过异常行，单独生成待办。未知城市需先在地理目录中核实。
- [正式发布](src/main/java/com/examtracker/review/PublicationService.java) 复用 B04 的地点、日期、报名和版本校验。允许新增、互补窗口和明确的单来源报名开始日期更新。相同记录仅刷新来源核验状态。人工值、跨来源冲突和无法确认的合并均留待审核。
- 只对同验证范围内未归档的有效场次计算缺失。默认达到 30% 且至少 5 条、至少 100 条或已有记录突然清空时冻结整批。全局参数见 V10 的 review.missing_*，source_plan 同名后缀字段可逐项覆盖。含解析异常的批次不累积逐场缺失次数。第一次缺失标记待核验，第二次生成任务，第三次暂停对应引用。其他有效来源仍可支持展示。
- 每小时扫描纯人工记录。默认 30 天到期，由 review.manual_interval_days 控制。暂缓后下一个周期再次提醒。历史场次停止主动复核。
- 超级管理员使用 `GET /api/v1/admin/settings/missing` 查询全局阈值，追加 `/sources/{计划ID}` 查询来源覆盖。向同一路径 PUT 提交 `{"version":0,"values":{"percent":30,"minimum":5,"absolute":100}}`，使用最新返回的版本。比例取 1–100 的整数，两项条数均为正整数。来源可显式提交 `values: null` 恢复继承，`effective` 给出实际生效值。版本冲突返回 409。操作与审计同事务，沿用 V10 字段。
- 按 B01 的专用测试库流程执行 `./mvnw clean verify`。[集成测试](src/test/java/com/examtracker/collector/ReviewFlowTest.java) 覆盖并发审批、异常分流、人工复核、日期更新和缺失保护。[阈值测试](src/test/java/com/examtracker/review/MissingLimitsTest.java) 不依赖数据库。

## B09 审计、清理与后台统计

启动时 Flyway 自动执行 [V11 迁移](src/main/resources/db/migration/V11__audit_retention_dashboard.sql)。V10 库只需升级一次。已有 V6 基线的库会顺序执行 V7–V11，无需手工重复导入。默认时区和期限见[项目设计 §9](../../doc/PROJECT_DESIGN.md#storage)。以下路径相对 `/api/v1/admin`，写入需要有效的会话及 CSRF 令牌。

### 两级管理员可读

| 方法与路径 | 用法 |
|---|---|
| `GET /dashboard` | 返回 UTC 统计时间、后台显示时区、四项汇总、各运行状态的计划数、各类待审数、最近 10 次采集和最近 10 次异常。异常包括失败、中断及取消，在线测试单独查日志。 |
| `GET /dashboard/{metric}` | 支持 COUNTRIES、BRANDS、SOURCES、EXAMS、PLANS。PLANS 可按 state 筛选 UNAUTHORIZED、PAUSED、PENDING、RUNNING、RETRYING、READY。 |
| `GET /reviews?status=PENDING&kind=FIRST_BATCH` | 按返回的待审分组 key 替换 kind，进入 B08 任务池。 |
| `GET /logs` | 按 category、action、status、actorId、targetId、from、until 组合查询。时间使用 ISO 8601，含起点、不含终点。类别为 LOGIN、OPERATION、COLLECTION、SCHEDULE。记录以 category 与 id 共同标识。 |

下钻和日志分页均从 page=1 开始，size 默认 20，最大 100。国家和品牌按启用且字典有效的采集组合去重。来源按这些组合下启用计划的 source_id 去重，一个来源可有多个运行计划。有效场次与公开端默认列表共享归档、状态和父子场次条件。

采集日志来自任务终态视图 collection_log，恢复时按实际状态更新。targetId 对应计划 ID，action 区分 COLLECTION 和 ONLINE_TEST。手动触发记录管理员 ID，登录失败不保存提交的用户名。调度记录包含采集扫描、审核补偿、人工复核扫描及清理。清理详情 details 是各项计数的 JSON 字符串。

### 超级管理员维护

- `GET /settings/retention` 读取策略。用 `PUT` 提交含 version 的完整对象。天数为 1–36500 的整数，批次统计期限不得短于发布或拒绝期限。scheduleZone、displayZone 使用 IANA 时区。manualIntervalDays 控制人工场次复核周期。版本冲突返回 409。
- `GET /settings/retention/sources/{id}` 中 id 为来源计划 ID。用 `PUT` 提交 days 和该计划的 version。days 为空值 null 时撤销单独期限。设置后，清理按批次创建时间核对来源上限。到期时即使有待办也会取消并记录 STORAGE_EXPIRED。
- 每分钟检查调度时区，在 03 时段按日期领取一次清理。错过时段或失败后可用 `POST /settings/retention/cleanup` 手动执行。每批独立提交，失败记录此前已提交的计数。缩短期限后需要立即生效时可手动触发。
- 常规清理保护未决待办、未处理的成功批次和未恢复中断。保留期从处理结束或最后审核结论起算，混合批次含拒绝项时按拒绝期限处理。自动发布时无变化且无需处理的有效重复行在事务内移除，原始计数不变。审核历史的 detailsExpired 为 true 时仅保留结论及可用的场次信息。
- 采集日志到期后退出查询，仍被批次引用或等待恢复的任务保留必要状态。清理不会删除正式或历史场次、场次变更历史和授权依据。

[Logback 配置](src/main/resources/logback-spring.xml) 默认写入工作目录 logs，可用 EXAMTRACKER_LOG_DIR 指定可写目录。按 UTC 日期或 20 MB 滚动并压缩。应用和错误归档分别限制为 768 MB、256 MB，策略更新提交后用于后续滚动。仅输出已知应用消息，异常保留类型和代码位置，避免请求内容和数据库参数进入日志。

验证沿用 B01 的独立测试库流程。重点见 [OperationsTest](src/test/java/com/examtracker/collector/OperationsTest.java)、[AdminAccessTest](src/test/java/com/examtracker/AdminAccessTest.java) 和 [SafeEventConverterTest](src/test/java/com/examtracker/audit/SafeEventConverterTest.java)。

## B10 来源接入核对

当前迁移至 V13。正式来源状态分见 [IELTS](../../doc/sources/IELTS.md) 和 [Goethe](../../doc/sources/GOETHE.md)。后台的考点目录仅供管理员查找渠道；单链接来源提交与考点–考试关联分别见 [V12](src/main/resources/db/migration/V12__goethe_intake.sql) 和 [V13](src/main/resources/db/migration/V13__center_exam_association.sql)。

### 通过 Chrome 获取考试日程

在运行 Spring Boot 的机器上安装 Google Chrome 稳定版，启动后端的用户需能访问图形桌面。首次构建时 Maven 获取 Playwright Java 及其驱动。升级后重启后端，在「来源与采集 → 维护」查看草稿和生效配置的获取方式。存在对应配置时，调度接口的 `onlineTestMode` 和 `collectionMode` 均为 `CHROME`。原有来源无需重建，旧的浏览器开关已移除。

每次请求启动临时独立窗口，读取网页或 JSON 正文后自动关闭。系统只访问已授权的 HTTP 或 HTTPS 标准端口，检查所有 DNS 结果，并将浏览器连接固定到已校验的公网地址。禁用页面脚本、下载和服务工作线程，不加载外部资源，不读取个人浏览器的 Cookie。浏览器启动超时 12 秒，导航与正文读取总预算 25 秒，单次读取超时 10 秒。依赖 JavaScript 二次请求的日程需另行核实。

Chrome 无法启动时任务会报告 `BROWSER_UNAVAILABLE`。网站返回 401 或 403 时，任务会报告 `ACCESS_DENIED` 并停止。可运行 `./mvnw -Dcollection.browser.test=true -Dtest=ChromeTransportTest test` 验证本机 Chrome 对 HTML、带查询参数的 JSON、重定向和拒绝访问等响应的处理。该测试仅访问本地测试页。

### Goethe-Zertifikat 多地区考次

在「来源与采集」粘贴歌德学院官网的单一等级链接，例如[英国 B1](https://www.goethe.de/ins/gb/en/m/spr/prf/gzb1.cfm)。旧链接若仍为「待核验」且没有采集计划，点击「重新匹配模板」。重新匹配会保留已有计划、草稿及权限状态。匹配成功只生成停用的草稿，不发起请求。

- 先匹配柏林 B1、新加坡等固定网址。其余链接按[官网路径](src/main/java/com/examtracker/datasource/adapter/GoetheExamPage.java)匹配所在国家的 `goethe.zertifikat.<国家小写代码>` 模板。沿用项目已开放的地区，支持 `/ins/国家/语言/…/prf/` 下的 A1 至 C2 等级页面，包括移动版、`ort/城市/` 以及 `gzsd1`、`gzsd2`。请求地址始终取自登记的官网链接。查询参数、PDF 和一般介绍页不会匹配通用模板。
- [通用解析器](src/main/java/com/examtracker/datasource/adapter/GoetheDates.java)读取 HTML 内的 schema.org JSON-LD。页面须有带总数的 ItemList 和可核验的 EducationEvent，支持内嵌考次或页面内引用。只收录明确标明的成人整场考试。以考试地点的当地日期为准，保留跨日范围及不同考点的同日场次。青少年考试不导入。单项报价、报名区间和余位不能作为考试日期的依据。
- 在「管理」中打开「样本预览」，用获准的 HTML 样本核对等级、日期、城市和考点。按网页中的名称维护地理字典及当地时区。在线测试仍需启用对应采集范围、完成权限审核，发布和启用计划沿用原流程。
- 新建停用的采集范围会影响该地区已公开考次的可见性。若尚无对应范围且已有公开考次，系统保留待核验链接，管理员可在「采集管理」中核对和配置范围。

| 诊断码 | 含义和处理 |
| --- | --- |
| `BROWSER_UNAVAILABLE` | 后端未能启动 Chrome。检查安装、桌面会话和运行权限。 |
| `ACCESS_DENIED` | 网站返回 401 或 403。核对允许自动访问的地址和权限。 |
| `GOETHE_NO_SCHEDULE` | 未找到可核实的成人整场日程。检查动态加载、页面错误或日程格式。此结果不会确认零场考试。 |
| `UNRESOLVED_LOCATION` | 在线测试已提取日期，但每行都有未匹配的城市或考点。先核对地理字典。 |
| `STRUCTURE_CHANGED` | 核对样本中的清单数量、考次引用、国家、等级和日期。 |

[英国模拟样本](src/test/java/com/examtracker/GoetheScheduleTest.java)仅验证解析行为。使用独立测试库并设置 `EXAMTRACKER_TEST_DB=true` 后，可用 `./mvnw -Dberlin.sample=/绝对路径/Berlin.html -Dtest=BerlinScheduleTest,GoetheScheduleTest,GoetheDatesTest,SourceIntakeTest test` 回放柏林样本并运行多地区测试。

### 新加坡候选模板

仅在 SG 对应的考试类型下提供 [Goethe](src/main/resources/templates/datasource/goethe/sg.yaml) 和 [IDP IELTS](src/main/resources/templates/datasource/ielts/sg.yaml) 两个 v1 模板。使用[专用 Java 解析器](src/main/java/com/examtracker/datasource/adapter/SingaporeAdapter.java)，只接受对应模板的固定设置。其他网址或格式请另建自定义规则。先核实并维护 Singapore 城市、考点官方名称与时区，再用有权使用的脱敏文件预览。

[隔离测试](src/test/java/com/examtracker/SingaporeScheduleTest.java)仅验证合成输入。实际 HTML、允许使用的范围、真实在线测试、首审及公开查询仍待核实。无完整证据时保持停用。

### 名称与等级

B07 的 HTML 和 JSON 规则可增配 `rules.examLabelMode`，`examName` 仍指定取值位置。省略或选 `EXACT` 时沿用原有字典精确匹配。更改模式会改变配置哈希，须重新在线验证，新范围仍需首审。保存草稿、申请访问许可和解析时均校验模式与品牌、考试类型是否一致。

| 模式 | 适用输入 |
|---|---|
| IELTS | IELTS Academic 或 IELTS General Training 的全称及去掉 IELTS 前缀的简写。已识别的另一类型跳过。 |
| GOETHE | Goethe-Zertifikat 后接一个空格和单个 A1 至 C2 等级。另有 level 列且与标题不一致时标记 CONFLICTING_LEVEL，交单行审核。 |

两种可选模式只处理目标国家。目标国家存在未知标题时整批标记 UNKNOWN_EXAM_LABEL，不能以空结果通过。本规则只解释单行名称，实际日期、地点、报名批次和完整性仍须按获准页面配置。见[名称解析](src/main/java/com/examtracker/datasource/adapter/ExamLabel.java)与[隔离测试](src/test/java/com/examtracker/ScheduleParserTest.java)。

### 只读核对

两级管理员可请求 `GET /api/v1/admin/sources/{id}/evidence?version={计划版本}`。计划不存在返回 404，版本冲突或未发布返回 409。核对仅读取本地数据，无外站请求。

- 以当前生效配置哈希为准。新在线测试结果在快照中附任务 ID，access 核对该计划、哈希及成功任务，返回实际请求、测试时授权和时间。旧快照缺少任务 ID、已清除测试凭据或日志过期时返回 null，不按时间猜测。当前授权依据仍从计划详情读取。
- firstReview 给出同一验证范围的最近首审任务及决定。没有任务时为 null，批次清理后行数为空。首审通过后仍可能没有当前公开场次。
- examples 复用公开查询默认条件，只计直接引用此生效来源的场次。按考试日期和 ID 给出前五项及总数，空数组表示零项。间接继承、手工引用和其他来源的场次不计入。checkedAt 是本地核对时间。验收时另外打开公开端核对来源与报名信息。

[IELTS 流程测试](src/test/java/com/examtracker/collector/ReviewFlowTest.java)和 [Goethe 流程测试](src/test/java/com/examtracker/collector/GoetheSourceTest.java)使用独立数据库、测试响应及可控时钟。[来源提交测试](src/test/java/com/examtracker/datasource/SourceIntakeTest.java)验证单链接建草稿、重复提交、无模板待核验、非 Goethe 与 CN 范围拒绝和考点关联迁移。真实验收仍依赖各地区获准的具体日程及首批实际记录。

## AI Rezeption

[模型配置、匿名对话接口示例、考点关联迁移及验证记录](AI_REZEPTION.md)
