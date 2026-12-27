# AI Rezeption 后端运行和验收

## 本地启动

1. 按 [后端 README](README.md#b01-构建与验证) 准备 JDK 21、MySQL 和管理员初始化变量。先备份已有库。Spring Boot 启动时由 Flyway 应用 [V13](src/main/resources/db/migration/V13__center_exam_association.sql)，无需手工导表。不会生成模拟考试或关联。
2. 参考[完整 macOS 安装和导入手册](../../doc/Gemma4本地接入手册.md)启动 Ollama，使用 `ollama list` 和 `ollama show gemma4-local` 确认已有本地模型。使用不同标签时同步更改下方配置。首次构建需要 Maven 解析 Spring AI 依赖。
3. 在本目录执行下列命令。IDEA 用户将同名变量填入运行配置，删除旧 REZEPTION_ENDPOINT。只配置 Ollama 根地址，Spring AI 自动访问 /api/chat。无需 OpenAI API Key。

```sh
export REZEPTION_OLLAMA_BASE_URL=http://127.0.0.1:11434
export REZEPTION_MODEL=gemma4-local
./mvnw spring-boot:run
```

[模型适配器](src/main/java/com/examtracker/rezeption/LocalIntentModel.java) 使用 Spring AI 2.0.4 的 ChatClient 和 OllamaChatModel，禁用模型自动拉取、自动重试和思考输出。原生 format 字段携带 Intent 的 JSON Schema。后端继续校验九个字段，公开对话响应和卡片契约保持原样。只使用可信本机服务，不要开启完整提示词或响应内容日志。

默认并发上限 REZEPTION_CONCURRENCY=2，输入上限 REZEPTION_MAX_LENGTH=500，推理预算 REZEPTION_TIMEOUT_MS=8000，最长可配置为 9000 毫秒。考试条件抽取使用 temperature=0 和 num_predict=256。先推理再开启只读事务，数据库查询事务预算 2 秒。客户端按 10 秒超时。取消 HTTP 请求后是否立即停止推理由运行时决定。

开发时通过 Vite 同源代理访问 /ai-rezeption。生产使用 HTTPS。匿名客户端先 GET /api/v1/auth/csrf，保留会话 Cookie，按返回的 headerName 和 token 发送 POST /api/v1/public/ai-rezeption/turns。管理员维护路径和字段见[接口约定](../../doc/AI_REZEPTION_API.md)。未启动模型时普通筛选页仍可独立工作。

## 普通问答与考试查询

- “今年是那一年”“今天几号”“现在几点”及常用英文问法由后端时钟直接回答，使用请求中的浏览器时区。只有整句符合时间问法时才直接回复，考试日期筛选仍走查询流程。
- 明确的考试查询和选项走原有目录校验与只读数据库查询。其余问题先由本机模型判断用途，结合是否已有查询、待补条件及上一轮是否为闲聊进行分类。分类与后续回答共用一次推理预算。
- 普通知识、解释和闲聊由本机模型生成，使用当前本地时间，没有联网检索能力。不会把闲聊内容当成考试场次数据。

闲聊响应的 `kind` 为 `CHAT`，`message` 为纯文本，`context` 沿用之前的查询条件。前端只在紧接闲聊的请求中附带上一轮 `previousChat`，其中 `question` 和 `answer` 分别为上轮问题与回复。查场次时不向模型传递闲聊记录。

## 本地模型回归测试

在等待等级或日期选择时，后端直接处理明确的选项，例如 B1、考试日期和报名开始日期。其他输入仍由本地模型抽取，后端校验字段、核对日期含义并通过公开目录解析地点。未提及日期的查询不会因为模型默认返回 TODAY 而只显示当天场次。

[LocalGemmaTurnTest](src/test/java/com/examtracker/LocalGemmaTurnTest.java) 使用真实 Ollama、Spring MVC 和 MySQL 验证等级追问、考试日期、报名开放日期及歧义澄清。先按后端 README 配置独立测试库和管理员变量，确认 Ollama 已加载本地模型。在后端目录执行以下命令。测试会在测试库应用迁移，样例场次随测试事务回滚。

```sh
EXAMTRACKER_TEST_DB=true EXAMTRACKER_TEST_OLLAMA=true ./mvnw -o -Dtest=LocalGemmaTurnTest test
```

## 联调样例

首轮请求如下。

```json
{"message":"德国的 Goethe","uiLocale":"zh-CN","timeZone":"Asia/Shanghai","context":null}
```

以下是缩略响应，ID 仅作示意，省略空字段和部分选项。后续请求应完整回传收到的 context。query 里的 ID 均为单元素数组，未选维度为 null。用户点击选项时将完整 name 作为 message，地点选项中的编号用于区分同名地点。field 和 pending 使用 EXAM、TYPE、LEVEL、PLACE、CITY、CENTER、DATE。

```json
{
  "kind":"CLARIFY","message":"请选择考试等级。","field":"LEVEL",
  "options":[{"id":7,"name":"B1"}],
  "context":{"query":{"typeIds":[3],"countryIds":[5],"scope":"CURRENT","sort":"EXAM_ASC","page":1,"size":10},"goal":"EXAMS","pending":"LEVEL"}
}
```

随后回复 B1，若有当前场次则返回 EXAMS。items、total、page、size 与相同参数的公开查询一致，GET /api/v1/public/exams?typeIds=3&levelIds=7&countryIds=5&scope=CURRENT&sort=EXAM_ASC&page=1&size=10 可对照核验。没有匹配场次时检查其他日期的当前场次及有效关联。以下为 CENTERS 的单条 items 示例。

```json
{"centerId":8,"name":"Institut","cityId":3,"cityName":"柏林","countryId":5,"countryName":"德国","officialUrl":null,"sessionAvailability":"NO_CURRENT_SESSIONS","evidence":{"sessionId":null,"sourceUrl":"https://example.org/proof","verifiedAt":"2026-01-01T00:00:00Z"}}
```

只有当前场次证据时提供 sessionId。仅地理目录、取消、延期未定、单独归档都不能证明关联。未找到证据返回 EMPTY，建议由用户主动提交后执行。OUT_OF_SCOPE 保留已确认条件。RESET 返回空上下文。业务结果均为 HTTP 200，故障返回非 200 和排障编号，例如 HTTP 504 的响应如下。

```json
{"code":"AI_TIMEOUT","requestId":"ec8efabd-c649-4103-9df1-5d55324540dc"}
```

日志按 requestId 查询，记录结果类型或错误码及耗时。400 需检查时区、日期与上下文，403 刷新 CSRF，429 降低并发，502 核对结构化输出能力，503 区分 AI_UNAVAILABLE 与 QUERY_UNAVAILABLE。

## 已执行验证和限制

- 本地 JDK 21.0.6、MySQL 9.4.0 独立临时库，启用 EXAMTRACKER_TEST_DB=true 后执行 ./mvnw -o package。122 项通过，0 失败，0 跳过。仅在专用测试库复跑。部署库未运行迁移。
- [对话接口测试](src/test/java/com/examtracker/TurnTest.java) 对比报名开始日期命中的完整公开卡片、数量及分页。[考点测试](src/test/java/com/examtracker/CenterProofTest.java) 覆盖日期范围、取消和启停。[模型 HTTP 测试](src/test/java/com/examtracker/rezeption/LocalIntentModelTest.java) 覆盖结构化响应、格式错误、繁忙、超时和离线。
- 模型适配器测试使用本机 Ollama HTTP 桩，覆盖 /api/chat 请求格式、严格输出检查、超时、错误码和单次调用。
- [V12](src/main/resources/db/migration/V12__goethe_intake.sql) 限定公开范围为中国以外的 Goethe-Zertifikat。未扩展生产数据范围。上海雅思等场景需要单独的联调目录。
- 尚无实际模型变体、量化和推理运行时信息。真实模型的准确率、冷启动、预热后 P95 和 3 秒达标比例待用[固定用例](../../doc/AI_REZEPTION_ACCEPTANCE.md)实测。不能用模型桩的耗时评估部署性能。
- 固定 40 条验收用例、独立验收数据、纯判定逻辑与真实浏览器执行器已交付（[用例与数据](../Frontend/acceptance/)、[验收记录](../../doc/AI_REZEPTION_ACCEPTANCE.md)）。当前为方案 C：未启动真实模型或后端执行端到端验收，验收记录中的通过数、冷启动和 P95 均为阻塞/待实测；`npm test` 的验收单元测试只验证判定/汇总逻辑与用例定义，不代表真实 Gemma 4 结果。模型接通后按记录第 4 节执行并回填，`503 AI_UNAVAILABLE` 轮次记为阻塞而非失败。
