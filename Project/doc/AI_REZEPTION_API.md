# ExamTracker AI Rezeption 接口设计

状态：首版接口草案。本文中的新增路径、字段及错误码供前后端联调使用。

[详细设计](AI_REZEPTION_DESIGN.md) · [双人分工](AI_REZEPTION_WORK_SPLIT.md) · [架构与流程图](AI_REZEPTION_FLOW.md)

## 1. 接口变更清单

首版新增一个匿名对话接口和三个管理员考点关联接口。现有公开查询、目录及后台考点维护接口保留原有路径、参数和响应结构。

| 操作 | 方法和路径 | 用途 |
| --- | --- | --- |
| 复用 | `GET /api/v1/public/exams` | 前端加载更多场次，继续使用该结果块的筛选条件和排序。对话后端复用同一公开查询服务。 |
| 复用 | `GET /api/v1/public/catalog` | 获取考试目录。对话后端用同一目录校验考试类型与适用等级。 |
| 复用 | `GET /api/v1/public/geography/filters` 及其他公开地理目录接口 | 匹配国家、城市、别名和考点。城市目录中的考点记录只能确认地点，考试关联需另有证据。 |
| 复用 | `GET /api/v1/auth/csrf` | 获取 POST、PUT 所需的 CSRF 请求头名称和令牌。 |
| 新增 | `POST /api/v1/public/ai-rezeption/turns` | 提交一轮对话，获取结构化结果。 |
| 新增 | `GET /api/v1/admin/geography/centers/{centerId}/exam-associations` | 查看指定考点的全部关联，包括已停用关联。 |
| 新增 | `POST /api/v1/admin/geography/centers/{centerId}/exam-associations` | 创建一条带官方证据的考试关联。 |
| 新增 | `PUT /api/v1/admin/geography/centers/{centerId}/exam-associations/{id}` | 按版本更新关联，包括重新核验和停用。 |

## 2. 匿名对话接口

`POST /api/v1/public/ai-rezeption/turns` 接收 JSON。服务端处理单轮请求，对话上下文由当前标签页保管。

| 请求字段 | 类型 | 约定 |
| --- | --- | --- |
| `message` | string | 必填。本轮输入，去除首尾空白后须非空，长度由服务端配置约束。 |
| `uiLocale` | string | 必填。首版为 `zh-CN` 或 `en`。固定提示按本轮提问语言输出，无法识别时使用站点语言。 |
| `timeZone` | string | 必填。可解析的 IANA 时区，用于转换「下个月」等相对日期。 |
| `context` | object 或 null | 首轮可省略。后续回传服务端给出的已确认查询和待澄清项。服务端逐轮重新校验目录 ID、范围和字段组合。 |

```json
{
  "message": "德国的 Goethe B1",
  "uiLocale": "zh-CN",
  "timeZone": "Asia/Shanghai",
  "context": null
}
```

> 范围边界：当前 V12 生产范围为中国以外的 Goethe-Zertifikat。请求「上海的雅思」时，公开目录中没有可用雅思类型，接口返回澄清且不返回任何雅思场次；具体期望见[验收记录](AI_REZEPTION_ACCEPTANCE.md)第 7 节与 `acceptance/cases.ts`。

业务结果使用 HTTP 200，通过 `kind` 区分。响应共有 `kind`、面向用户的 `message` 和下一轮所用的 `context`。重置时 `context` 为 null。

| `kind` | 专有字段 | 处理方式 |
| --- | --- | --- |
| `CLARIFY` | `field`、可选的 `options` | 只追问一个字段。候选项含可显示的名称和对应的目录 ID。前端保留已确认条件，下一轮提交用户的选择。 |
| `EXAMS` | `query`、`total`、`page`、`size`、`items` | `query` 使用现有公开场次接口的字段名。卡片元素沿用现有公开响应。 |
| `CENTERS` | `query`、`items` | 返回按地点匹配的考点及证据。全国查询时前端可以按城市分组。 |
| `EMPTY` | `query`、可选的 `suggestion` | 说明实际执行的条件和空结果。用户确认后再放宽条件或查看同城考点目录。 |
| `OUT_OF_SCOPE` | 无 | 明确告知对应信息超出系统范围。 |
| `RESET` | 无 | 清除最近查询和待澄清项。 |

### 2.1 查询条件和分页

- 场次查询复用 `typeIds`、`levelIds`、`countryIds`、`cityIds` 和 `centerIds` 等已有参数。用 `examFrom`、`examTo` 筛选考试日期，用 `registrationFrom`、`registrationTo` 筛选报名开始日期。日期以 `YYYY-MM-DD` 返回。
- 首轮场次查询从第 1 页开始，`size=10`，默认 `scope=CURRENT` 和 `sort=EXAM_ASC`。前端先展示最多 5 条，保留同一页的剩余项。缓存展示完后使用该结果块的 `query` 请求下一页，按场次 ID 去重。加载更多直接调用场次接口。
- 场次结果的日期、卡片、数量和链接取自公开查询数据。对话服务可通过场次模块提供的公开查询入口调用现有逻辑，沿用筛选首页的可见性、状态和分页规则。

### 2.2 对话考点卡片

| 字段 | 含义 |
| --- | --- |
| `centerId`、`name` | 考点 ID 与官方名称。 |
| `cityId`、`cityName`、`countryId`、`countryName` | 位置信息，用于显示和城市分组。 |
| `officialUrl` | 可空。已有考点记录中的官网，由对话响应提供，卡片标为「考点官网」。 |
| `sessionAvailability` | `HAS_MATCHING_SESSIONS`、`NO_SESSIONS_IN_RANGE` 或 `NO_CURRENT_SESSIONS`。有其他日期场次时使用日期范围状态。 |
| `evidence` | 可核验依据。可为公开当前场次，也可为管理员关联中的官方来源及核验日期。 |

考点官网字段从数据库中的既有考点属性读取。公开地理接口目前返回考点 ID、名称和时区，首版由对话考点 DTO 补齐展示所需字段。只有目录记录时按空结果规则处理，取消、延期未定和单独归档状态不足以确认考试关联。

### 2.3 错误约定

| HTTP 状态 | 建议错误码 | 界面行为 |
| --- | --- | --- |
| 400 | `INVALID_REQUEST` | 提示修正请求，例如缺少输入、时区无效或上下文格式错误。 |
| 403 | CSRF 校验失败 | 从现有令牌接口恢复请求条件，提示重试。 |
| 429 | `AI_BUSY` | 提示稍后重试，保留输入。 |
| 502 | `AI_OUTPUT_INVALID` | 模型输出无法解析，提供重试和筛选入口。 |
| 503 | `AI_UNAVAILABLE` 或 `QUERY_UNAVAILABLE` | 模型或查询服务不可用，保留已确认条件。 |
| 504 | `AI_TIMEOUT` | 服务端可返回超时错误。前端达到 10 秒时也进入超时流程。 |

应用错误建议返回 `code` 和用于排障的 `requestId`。框架层错误可按 HTTP 状态处理。业务查无结果使用 HTTP 200 和 `EMPTY`。

## 3. 后台考点关联接口

后台路径使用第 1 节所列地址，`centerId` 以 URL 为准。创建或更新使用 JSON。字段采用以下首版约定。

| 字段 | 创建 | 更新 | 含义 |
| --- | --- | --- | --- |
| `typeId` | 必填 | 必填 | 现有考试类型 ID。 |
| `levelId` | 按考试要求 | 按考试要求 | 适用时填写与该类型关联的等级 ID，否则传 null。 |
| `sourceUrl` | 必填 | 必填 | 证明该考点与该考试有关的官方来源，沿用现有 URL 校验。 |
| `verifiedAt` | 必填 | 必填 | ISO 8601 时间，表示人工核验时间。 |
| `enabled` | 必填 | 必填 | 是否用于公开考点查询。 |
| `version` | 省略 | 必填 | 使用列表或上次保存响应中的版本执行并发校验。 |

列表返回 HTTP 200 及关联数组；创建返回 HTTP 201；更新返回 HTTP 200。单条响应包含 `id`、`centerId`、业务字段和最新 `version`。考点或目标关联不存在、关联不属于 URL 内指定考点时返回 404。版本冲突或重复有效关联返回 409。

数据库约束覆盖 `levelId=null` 的重复关联情形。对话查询只采用仍启用的关联及公开可用的考试、考点与父级地理目录。后台停用使用 PUT，并复用现有管理员写入权限和审计习惯。

## 4. 接入和联调

1. **放行单一路径。** 当前 Spring Security 对 `/api/v1/public/**` 仅允许匿名 GET。增加对本轮对话 POST 路径的匹配。首版建议沿用现有 CSRF 令牌机制：前端以同源请求取得令牌，再按返回的 `headerName` 发送请求头。CSRF 会话与对话上下文分别处理。
2. **共享公开查询逻辑。** 现有 `SearchService` 为包内类。由考试模块提供对话编排层可调用的公开查询入口，继续使用公开查询模式。现有筛选页和后台场次接口原样调用。
3. **明确模型边界。** 本地模型只提供候选意图和条件；应用校验后调用公开业务查询。原始输入通过 POST 请求体传输，服务器日志记录请求编号、耗时和错误类别等元数据。
4. **联调验收。** 验证匿名用户取得令牌后可提交对话，后台关联写入仅允许已有管理员角色。覆盖有效场次、分页第 5 至 10 条、待澄清、考点官网、停用关联、指定日期无场次、模型超时以及历史或未发布场次的可见性。用相同查询条件对比对话结果和现有筛选页，核对卡片字段、数量及排序。固定 40 条端到端用例、独立验收数据与执行器见[验收记录](AI_REZEPTION_ACCEPTANCE.md)；真实模型未实测前，相关字段标为待实测。
