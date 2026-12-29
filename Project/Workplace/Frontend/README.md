# 前端模块边界

依据 [项目设计](../../doc/PROJECT_DESIGN.md) 第 4、5、7、8 节。下表按模块列出首版交付目标。模块编号对应[提交日期表](../../doc/GIT_SCHEDULE.md)。

| 模块 | 建议路径 | 负责内容 | 验收要点 |
|---|---|---|---|
| F01 共享界面 | src/shared、src/locales | 包豪斯主题、日期格式、多语言资源及通用控件 | 公开端和后台均为简体中文、英语。切换主题和语言不丢失查询条件。 |
| F02 筛选 | src/public/filters | 分面数量、多选、双日期、URL 同步 | 桌面即时更新，移动端确认应用。过期响应不覆盖新结果。 |
| F03 考试卡片 | src/public/exams | 排序、分页、展开、来源状态和报名入口 | 以场次分页，可同时展开多张卡片。保留全部批次并高亮命中项。 |
| F04 后台基础 | src/admin/access、src/admin/catalog | 管理员登录、账户、地理与考试字典、人工维护 | 匿名查询不依赖后台会话。账户管理限超级管理员。 |
| F05 来源与调度 | src/admin/sources | 配置组合、草稿差异、测试、发布、采集冷却 | 显示真实验证状态，区分配置生效与信息公开。 |
| F06 审核与运维 | src/admin/review、src/admin/operations | 首审、冲突、核验、仪表盘、日志、保留策略 | 冲突提示刷新。全部统计来自真实业务库。 |

## 跨模块约定

- 公开端只调用查询接口。筛选、翻页、语言切换、展开卡片均不得触发官方采集。
- 查询条件写入 URL，语言和主题偏好写入 LocalStorage。卡片展开与未提交的筛选条件仅驻留内存。
- 权限由服务端执行。界面根据角色显示操作入口，拒绝或版本冲突时保留可供核对的信息。
- 无真实记录显示空状态。测试样本仅在隔离测试中使用，不发布至用户端或答辩环境。

## F01 运行与验证

本目录使用 Vue 3、Vue I18n、TypeScript 和 Vite。推荐 Node.js 24 与 npm 11。在本目录执行 `npm ci` 安装锁定依赖，再用 `npm run dev` 启动。图标与字体随应用构建，无需访问外部字体服务。

- 先按[后端运行说明](../Backend/README.md)启动服务。开发服务器默认将 `/api/v1/public/` 转发至 `http://127.0.0.1:8080`。后端端口不同时，在启动 Vite 前设置 `EXAMTRACKER_API_ORIGIN` 为其地址。生产环境需由同源反向代理提供该路径。
- `npm test` 检查语言回退、日期精度、时区、查询参数和分面计数复用。`npm run build` 执行类型检查并构建到 `dist/`。
- `npm run test:e2e` 使用本机 Chrome 和临时 Vite 服务，需空闲端口 5176。也可在安装 Playwright Chromium 后设置 `PLAYWRIGHT_CHANNEL=chromium`。浏览器测试在页面内拦截公开接口，仅使用隔离样本，无需启动后端。

共享界面位于 [src/shared](src/shared/)，中英文资源位于 [src/locales](src/locales/)。首次打开跟随系统主题，语言按浏览器偏好选择，不支持时使用英语。手动选择保存在 `examtracker.locale` 和 `examtracker.theme`，禁用本地存储时仅本次页面有效。

## F02 多选与查询恢复

公开页使用 [B03 地理与考试目录及 B04 查询接口](../Backend/README.md)，请使用包含 `GET /api/v1/public/geography/filters` 的后端版本。无需新增 SQL 迁移。

- [筛选控件](src/public/filters/FacetSelect.vue)支持八个维度的多选。在当前语言下显示名称，搜索可匹配其他已维护的名称及城市别名。国家、城市和中心可独立选择。标签可逐项移除，包括链接中的已停用选项。
- [场次查询](src/public/schedule.ts)使用服务端返回的分面计数。未选且计数为零的选项置灰。新条件只改变一个维度时，可以继续使用该维度的计数。其他受影响的计数等下一次查询返回再显示。
- 桌面端修改筛选后防抖 300 毫秒，并取消过期请求。宽度不超过 980px 时使用抽屉，点击“应用筛选”才提交草稿。关闭抽屉、前进或后退都会放弃未提交的改动。
- [URL 参数](src/public/filters/query.ts)与 B04 同名。多选值以逗号分隔，两组日期范围可独立设置。修改条件、排序或每页条数回到第 1 页。刷新与浏览器导航按链接恢复整组参数。每页条数优先使用 URL 中的有效值，再读取 `examtracker.size`，缺省为 20。
- 空库没有已发布场次时，正常显示空状态和零计数。

## F03 考试卡片与分页

[考试卡片](src/public/exams/ExamCard.vue)直接使用 B04 返回的场次、报名批次和来源。沿用 V6 数据库结构。可同时展开多张卡片，展开时不发请求。语言切换保留展开状态，翻页或刷新后收起。

- 摘要取全部批次最早的已知报名日期。[报名详情](src/public/exams/RegistrationDetails.vue)展示全部批次，用“日期命中”标出符合报名日期筛选的批次。报名时刻按官方当地时间显示，仅有日期时不补时刻。
- 报名地址和官方来源独立展示。已取消、延期未定及归档场次保留报名信息供核对，仅将官方来源作为可点击链接。来源的最近核验时间标明 UTC。
- [数字分页](src/public/exams/ResultPages.vue)沿用服务端的场次总数和排序。页码、每页条数与筛选条件可通过 URL 恢复。
- [单元测试](tests/exams.test.ts)检查渠道链接、来源状态和页码。[浏览器测试](tests/exams.spec.ts)检查卡片对比、日期命中、移动端、语言切换及翻页，运行方式见上文。

## F04 管理后台

公开页底部链接或直接访问 `/admin`。界面沿用公开页的语言和主题。公开查询始终省略 Cookie，后台按需加载，使用 [B02–B04 接口](../Backend/README.md#b02-管理员与会话)。F04 本身无新增迁移；考点–考试关联使用 [V13 迁移](../Backend/src/main/resources/db/migration/V13__center_exam_association.sql)。请使用包含 [Spring Security 错误转发修复](../Backend/src/main/java/com/examtracker/security/SecurityConfig.java) 的新版后端，否则业务冲突可能显示为权限错误。

后台登录后默认进入“场次维护”，常用入口为「场次维护」「待审核」「来源与采集」「仪表盘」；低频入口归入可展开的「基础数据」（考试字典、地理字典）和「系统设置」（审计日志、修改密码；超级管理员另有账户管理、缺失保护、保留策略）。同一时间只展开一个分组；从仪表盘跳转日志会自动展开「系统设置」。窄屏下常用入口排成两行，低频分组在下方，当前角色不可见的入口不渲染。

### 本地联调

按后端说明启动服务，再在本目录执行 `npm run dev`，打开 Vite 打印的地址（默认 `http://localhost:5173/admin`）。前端和后端均在本机时可直接登录，Vite 会为本机 HTTP 会话调整 Cookie，页面会自动处理 CSRF 令牌。如需修改后端地址，设置 `EXAMTRACKER_API_ORIGIN`。

如需本地 HTTPS，可用 localhost 的受信任开发证书和私钥启动 Vite。

```sh
EXAMTRACKER_TLS_CERT=/path/to/localhost.pem \
EXAMTRACKER_TLS_KEY=/path/to/localhost-key.pem \
npm run dev -- --host localhost
```

生产环境使用同源 HTTPS 反向代理转发 `/api/v1/public/`、`/api/v1/auth/`、`/api/v1/admin/`，保留 Cookie 和 CSRF 请求头，前端 `/admin` 与 `/admin/` 回退到 `index.html`。

- [登录与账户](src/admin/access/)在登录前及认证成功后分别请求 CSRF 令牌。临时密码登录后先改密，再重新登录。超级管理员可新增、启停普通管理员及重置其密码。会话失效后，下一次请求回到登录界面。写入失败不会自动重发。
- [字典](src/admin/catalog/Dictionary.vue)支持国家、考试语言的多语言名称和启停，城市、别名、考点、品牌、考试类型与等级维护。城市按国家选择，考点和别名按城市选择。字典启用不触发采集。
- [考点–考试关联](src/admin/catalog/AssociationPanel.vue)：在「地理字典 → 考试中心」行点「考试关联」打开。列表显示类型、等级、UTC 核验时间与官方证据链接；可新增与编辑关联（含停用），更新携带列表中的 `version`。等级由所选考试类型决定：不设等级的类型必须留空，设等级的类型必须选一个可用等级；证据地址须为不含凭据与片段的 HTTP(S) URL，核验时间按 UTC 填写且不得晚于当前时间。停用只把 `enabled` 置为 false，不删除记录。接口见 `Project/doc/AI_REZEPTION_API.md` 第 3 节，纯校验逻辑见 [associations.ts](src/admin/catalog/associations.ts)。
- [场次](src/admin/exams/)默认列出全部时期，含未发布与已归档记录。列表以考试名称、等级、日期和考点识别场次，编号作辅助信息；场次状态（正常/改期/取消/延期）、发布状态（已发布/未发布）与归档标记分开展示为标签。仅当日期范围或场次状态被选择后才出现「重置」。窄屏下编辑按钮始终可见且不产生横向滚动。新场次默认不公开。全国安排需手填归档时区，城市和考点使用字典时区。报名时间保持官方精度。批次标识使用字母、数字、点、下划线或短横线，最长 64 位。只编辑本级批次，沿用上级时保留继承关系。
- 保存场次会按人工核验处理，请先核实官方来源。编辑锁定考试类型、等级、国家和上级场次。变更日期时选择改期。版本冲突时先核对表单内容，再关闭并重新读取记录。版本历史可展开查看保存时的字段快照。

`npm test` 包含[后台数据与验证规则](tests/admin.test.ts)与[考点关联校验](tests/associations.test.ts)。停止其他 Vite 开发进程后，在未设置 TLS 环境变量的终端运行 `npm run test:e2e`。[后台浏览器测试](tests/admin.spec.ts)拦截管理接口，真实会话 Cookie 和数据库写入需另用独立数据库与 HTTPS 联调。

## F05 来源与采集

两级管理员均可在 `/admin` 打开“来源与采集”。沿用 [F04 的本地联调配置](#本地联调)，无需新增 SQL。接口依赖后端 [B05 来源配置](../Backend/README.md#b05-来源与授权)、[B06 调度](../Backend/README.md#b06-集中采集与调度)和 [B07 样本预览](../Backend/README.md#样本与正式数据)。仅做本地联调时，使用独立数据库并在后端设置 `EXAMTRACKER_COLLECTION_ENABLED=false`。此时在线测试与立即采集不可用，手动预览仍可操作。

在线测试与采集由后端统一通过 Playwright 驱动本机 Chrome 读取页面，未安装 Chrome 时仍可使用来源配置、手动预览和授权流程。来源列表对没有计划的「待核验」链接显示「重新匹配模板」：匹配新加坡整页、柏林 B1 或 `goethe.zertifikat.<国家代码>` 单一等级页面后生成停用草稿，不替换已有计划、不发起请求。调度区显示获取方式；`BROWSER_UNAVAILABLE`、`ACCESS_DENIED`、`GOETHE_NO_SCHEDULE`、`UNRESOLVED_LOCATION`、`STRUCTURE_CHANGED` 会附带中文处理提示。样本预览区分「没有可核实日程」与正常行，多地区行可显示跨日范围。

1. 在[组合与计划](src/admin/sources/Sources.vue)选择国家和考试类型。新增组合默认关闭，周期默认 7 天。停用组合会影响公开展示。重新启用前检查该组合已有的生效计划。
2. [添加来源](src/admin/sources/DraftEditor.vue)时分开填写官方引用地址和实际请求地址。保存草稿后可对比生效配置。模板升级时可保持现状、忽略该版本，或在编辑器中选择新版载入默认值，再按需合并原有自定义项。未匹配模板时可手动设置 HTML 或 JSON 规则，字段见[解析规则说明](../Backend/README.md#配置-rules)。
3. 在[样本预览](src/admin/sources/SamplePanel.vue)中提交 UTF-8 文本或文件，最多 2 MiB。分页草稿可一次选取多个文件，按文件名中的数字排序，上传前核对顺序。上限按整批计算。手动缓存可按保存后的规则重新解析。预览在线缓存只读取已有样本。两类缓存可一并清除。手动预览不会授予发布资格。
4. [审核授权](src/admin/sources/ReviewEditor.vue)时逐项确认权限，记录依据、限制、最小间隔和可选的 UTC 到期时间。收紧或撤销授权可能立即停止计划。组合启用且授权有效后，显式确认在线测试才会提交任务。已受理仅表示排队或合并，页面短时轮询本地任务状态，之后可点“刷新状态”。
5. [来源详情](src/admin/sources/PlanPanel.vue)仅接受与当前配置哈希匹配的服务端在线验证结果。发布后首次启用需单独确认。发布到已启用的计划、启用或恢复计划可能触发真实访问。配置生效与场次通过首审分别显示。调度区按草稿和生效地址展示访问状态，倒计时依据服务端允许时间与浏览器时钟计算，最终由服务端判定。

[单元测试](tests/sources.test.ts)覆盖配置合并、授权、测试凭据和冷却边界。[浏览器测试](tests/sources.spec.ts)使用隔离接口检查上传、模板更新、并发冲突、任务状态、发布与限频。测试不访问考试机构网站。

## F06 审核与运维

沿用 [F04 的本地联调配置](#本地联调)，后端需完成 [B08 审核](../Backend/README.md#审核接口)和 [B09 审计、清理与统计](../Backend/README.md#b09-审计清理与后台统计)迁移。两级管理员登录后均可使用以下功能。

- [仪表盘](src/admin/operations/Dashboard.vue)顶部先展示「待审核」与「采集异常」：有待办时显示各类数量，可直接进入审核池；有异常时列出最近原因（如退避、限频、访问被拒）与 HTTP 状态，并提供「查看日志」跳转到按该计划过滤的采集日志，无异常时显示一行摘要。下方再展示四项汇总数字、来源计划与「最近采集」折叠区。点击数字查看明细，按计划状态查看来源，按待办类别进入审核池。最近采集及异常可跳转至该计划的采集日志。
- [公共审核池](src/admin/review/Reviews.vue)列表优先显示任务类型、摘要（考试、国家、城市或日期）与本地化后的待处理原因。进入[审核动作](src/admin/review/ReviewDetail.vue)后先看「需要判断的差异」：日期、状态、等级、城市、考点、来源或报名批次的变更以「原值 → 新值」展示；批次级任务先看有效行、异常行与缺市场次。核对完整采集记录与当前场次后再选择审核动作。首次批量审核含有效全国记录时须核实归档时区。遇到未知城市先维护地理字典。确认改期时先查询原场次并核对范围和版本。修正通过审核接口一次提交。遇到 409 时保存好待核对的输入，关闭弹窗，刷新任务后再判断。
- [审计日志](src/admin/operations/Logs.vue)默认只显示类别与 UTC 起止时间；操作代码、状态、管理员和目标对象收在「更多筛选」，已在填写时自动展开并在标题处提示。从仪表盘或保留策略跳转时带入来源计划编号，可「清除筛选」一次性清空全部条件。原因代码按中英文显示可读说明，未知代码保留原值。输入时间按 UTC 解释，包含开始时间，排除结束时间。后台时间戳使用服务端显示时区，浏览器无法识别时回退至 UTC。考试和报名日期保留来源当地值。

超级管理员在[缺失保护](src/admin/operations/MissingPolicy.vue)中设置缺失比例、最少条数和绝对条数。按来源计划 ID 查询实际值，可单独调整或恢复全局阈值。仅影响后续批次。版本冲突时保留对话框输入，核对最新值后再提交。

仅超级管理员可修改[保留策略](src/admin/operations/Retention.vue)。全局设置与单个来源计划独立校验版本。按计划 ID 查询上限，清空天数可恢复全局策略。来源上限到期可能取消待办。手动清理按已保存的策略执行，需勾选确认。若请求超时，先查调度日志中的 RETENTION_CLEANUP 及清理计数，再决定是否重试。

[单元测试](tests/operations.test.ts)检查动作、版本、时区、期限边界、原因映射与审核差异计算。[浏览器测试](tests/operations.spec.ts)使用隔离接口验证筛选、审核、冲突、清理确认、异常跳转和清除筛选。真实来源接入与首批核验按 [B10 计划](../../doc/GIT_SCHEDULE.md)单独验收。

## AI Rezeption 对话页

[对话页](src/public/rezeption/AiRezeption.vue)位于独立路径 `/ai-rezeption`，复用公开端的 `Toolbar.vue`、`theme.css`、`ExamCard.vue`、报名详情与目录加载。主导航在公开端显示「筛选查询 / AI Rezeption」两个入口。页面只调用 `POST /api/v1/public/ai-rezeption/turns` 与 `GET /api/v1/public/exams`，不触发采集。

- 会话状态见 [useRezeption.ts](src/public/rezeption/useRezeption.ts)，纯逻辑与文案映射见 [model.ts](src/public/rezeption/model.ts)，历史会话管理见 [history.ts](src/public/rezeption/history.ts)。每个标签页一次提交一轮；取消、新对话或离开页面后丢弃迟到响应。发送前从 `/api/v1/auth/csrf` 取令牌并保留会话 Cookie，失败写入 `code`/`requestId`。
- 对话历史侧边栏见 [HistorySidebar.vue](src/public/rezeption/HistorySidebar.vue)：首条提问作为标题，按「今天 / 昨天 / 更早」分组并按更新时间倒序，最多保留 50 条；支持关键词搜索（标题、提问与回复，多词同时命中）、点击切换（恢复消息、选项与卡片缓存，后续提问沿用该会话的 `context`）、单条删除与清空（均需二次确认）。桌面端默认展开，窄屏以抽屉覆盖并在选择后自动收起，Esc 可关闭。历史保存在同一标签页的 `sessionStorage`（`examtracker.rezeption.history`），关闭标签页不保留，不依赖后端账户；当前会话（`examtracker.rezeption`，version 2 带对话编号）仍可在刷新后恢复。清空历史后当前对话继续显示但不自动重新归档，再次提问才记为新的历史条目。旧版无编号会话首次加载时自动纳入历史。
- 六类响应：`CLARIFY` 显示单个追问与可选按钮；`EXAMS` 先展示 5 张卡片并缓存同页其余 5 张，之后按该结果的 `query` 请求公开场次下一页并按场次 ID 去重；`CENTERS` 按城市分组，标注有匹配场次/所选日期暂无场次/暂无当前场次，并区分「考点官网」「核验依据」「查看场次」；`EMPTY` 提供放宽建议与筛选入口；`OUT_OF_SCOPE`、`RESET` 保留上下文或清空条件。
- 会话保存在 `sessionStorage`（`examtracker.rezeption`），刷新后恢复；存储不可用时退回内存。新对话清空存储与消息。请求中断后恢复时保留提问并给出重试入口。
- 失败区分繁忙、超时、非法请求、服务不可用、模型输出、网络、CSRF 与取消；失败消息保留原提问，提供「重试」与「使用筛选查询」，后者把已确认条件编码为 `/?typeIds=...` 等筛选页参数。
- 中英文资源位于 `src/locales/zh-CN.ts`、`en.ts` 的 `nav` 与 `rezeption` 段；卡片沿用站点语言与官方名称。

`npm test` 中的 [rezeption.test.ts](tests/rezeption.test.ts) 覆盖查询快照、筛选/考点链接、5+5 分页与去重、条件摘要、城市分组、失败分类与会话恢复；[history.test.ts](tests/history.test.ts) 覆盖历史标题、快照/中断恢复、排序与上限、搜索、日期分组、切换/删除/清空、旧会话迁移与存储损坏容错。[rezeption.spec.ts](tests/rezeption.spec.ts) 用隔离接口验证澄清、卡片与加载更多、考点分组、空结果与超范围、超时重试、刷新恢复、语言切换、375/768 宽度布局，以及历史侧栏的切换、搜索、删除/清空、刷新保持与窄屏抽屉。

**AI Rezeption 验收材料**位于 [acceptance/](acceptance/)：[40 条固定中英文用例](acceptance/cases.ts)、[独立验收库固定数据](acceptance/seed.sql)、[纯判定与汇总](acceptance/judge.ts)、[真实浏览器执行器](acceptance/live.ts)。`npm test` 含 [acceptance.test.ts](tests/acceptance.test.ts)，验证用例定义、查询/日期规范化、各类响应断言、首轮单列与预热后 P95/3 秒占比汇总；[AI_REZEPTION_ACCEPTANCE.md](../../doc/AI_REZEPTION_ACCEPTANCE.md) 记录前置数据、运行方式和实测表。**当前为方案 C：真实模型验收未执行，相关字段为阻塞/待实测**；`npm test` 通过不代表真实模型端到端达标。运行真实验收需独立数据库、运行中的后端与本地模型，并按记录第 4 节操作；Windows 未装 Playwright Chromium 时可设 `PLAYWRIGHT_CHANNEL=msedge` 使用本机 Edge。

## B10 来源接入核对

配合[新版后端](../Backend/README.md#b10-来源接入核对)使用。在“来源与采集”选择 IELTS Academic、IELTS General Training 或 Goethe-Zertifikat 的组合后，可手动打开对应品牌的考点目录。页面不会自动请求目录或将其填入来源。草稿的“考试名称解析”默认精确匹配，核实日程列的实际内容后再选品牌规则。

新加坡组合下可选 `goethe.sg.dates` 或 `ielts.sg.idp`；德国组合下可用 `goethe.de.berlin.b1`；其他已开放国家的 Goethe 单等级页面使用 `goethe.zertifikat.<国家小写代码>`。核对[来源说明](../Backend/README.md#新加坡候选模板)、[多地区考次说明](../Backend/README.md#goethe-zertifikat-多地区考次)并单独填写官方引用地址。选择模板仅载入固定设置，不会发请求、授予权限或发布场次；通用模板的请求地址取自官方引用地址。

自定义草稿可在“解析格式”选择“分组解析（Java）”，按[规则说明](../Backend/README.md#分组和分页)填写组及行的定位方式。勾选“启用按页码采集”后需核对整个页码范围的许可。每页须能验证页码、总页数及本页完整性。

发布配置后，展开[核对接入记录](src/admin/sources/EvidencePanel.vue)，核对生效哈希、在线请求与首审批次。记录按查询时点显示，点击“重新核对”刷新。版本冲突时先刷新来源状态。点击“打开公开查询”按同一国家、考试类型查看结果，逐场核对引用地址。同组合可能有其他来源，公开列表总数与单来源计数可以不同。
