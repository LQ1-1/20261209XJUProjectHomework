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

公开页底部链接或直接访问 `/admin`。界面沿用公开页的语言和主题。公开查询始终省略 Cookie，后台按需加载，使用 [B02–B04 接口](../Backend/README.md#b02-管理员与会话)。本阶段没有新增数据库迁移。请使用包含 [Spring Security 错误转发修复](../Backend/src/main/java/com/examtracker/security/SecurityConfig.java) 的新版后端，否则业务冲突可能显示为权限错误。

### 本地联调

后端会话 Cookie 保持 Secure。准备一对适用于 localhost 的受信任开发证书和私钥，放在仓库外。按后端说明启动服务，再在本目录用实际文件路径启动 Vite。

```sh
EXAMTRACKER_TLS_CERT=/path/to/localhost.pem \
EXAMTRACKER_TLS_KEY=/path/to/localhost-key.pem \
npm run dev -- --host localhost
```

通过 Vite 打印的 HTTPS 地址访问 `/admin`。如需修改后端地址，另设 `EXAMTRACKER_API_ORIGIN`。生产环境使用同源 HTTPS 反向代理转发 `/api/v1/public/`、`/api/v1/auth/`、`/api/v1/admin/`，保留 Cookie 和 CSRF 请求头，前端 `/admin` 与 `/admin/` 回退到 `index.html`。

- [登录与账户](src/admin/access/)在登录前及认证成功后分别请求 CSRF 令牌。临时密码登录后先改密，再重新登录。超级管理员可新增、启停普通管理员及重置其密码。会话失效后，下一次请求回到登录界面。写入失败不会自动重发。
- [字典](src/admin/catalog/Dictionary.vue)支持国家、考试语言的多语言名称和启停，城市、别名、考点、品牌、考试类型与等级维护。城市按国家选择，考点和别名按城市选择。字典启用不触发采集。
- [场次](src/admin/exams/)默认列出全部时期，含未发布与已归档记录。新场次默认不公开。全国安排需手填归档时区，城市和考点使用字典时区。报名时间保持官方精度。批次标识使用字母、数字、点、下划线或短横线，最长 64 位。只编辑本级批次，沿用上级时保留继承关系。
- 保存场次会按人工核验处理，请先核实官方来源。编辑锁定考试类型、等级、国家和上级场次。变更日期时选择改期。版本冲突时先核对表单内容，再关闭并重新读取记录。版本历史可展开查看保存时的字段快照。

`npm test` 包含[后台数据与验证规则](tests/admin.test.ts)。停止其他 Vite 开发进程后，在未设置 TLS 环境变量的终端运行 `npm run test:e2e`。[后台浏览器测试](tests/admin.spec.ts)拦截管理接口，真实会话 Cookie 和数据库写入需另用独立数据库与 HTTPS 联调。

## F05 来源与采集

两级管理员均可在 `/admin` 打开“来源与采集”。沿用 [F04 的 HTTPS 配置](#本地联调)，无需新增 SQL。接口依赖后端 [B05 来源配置](../Backend/README.md#b05-来源与授权)、[B06 调度](../Backend/README.md#b06-集中采集与调度)和 [B07 样本预览](../Backend/README.md#样本与正式数据)。仅做本地联调时，使用独立数据库并在后端设置 `EXAMTRACKER_COLLECTION_ENABLED=false`。此时在线测试与立即采集不可用，手动预览仍可操作。

1. 在[组合与计划](src/admin/sources/Sources.vue)选择国家和考试类型。新增组合默认关闭，周期默认 7 天。停用组合会影响公开展示。重新启用前检查该组合已有的生效计划。
2. [添加来源](src/admin/sources/DraftEditor.vue)时分开填写官方引用地址和实际请求地址。保存草稿后可对比生效配置。模板升级时可保持现状、忽略该版本，或在编辑器中选择新版载入默认值，再按需合并原有自定义项。未匹配模板时可手动设置 HTML 或 JSON 规则，字段见[解析规则说明](../Backend/README.md#配置-rules)。
3. 在[样本预览](src/admin/sources/SamplePanel.vue)中提交 UTF-8 文本或文件，最多 2 MiB。手动缓存可按保存后的规则重新解析。预览在线缓存只读取已有样本。两类缓存可一并清除。手动预览不会授予发布资格。
4. [审核授权](src/admin/sources/ReviewEditor.vue)时逐项确认权限，记录依据、限制、最小间隔和可选的 UTC 到期时间。收紧或撤销授权可能立即停止计划。组合启用且授权有效后，显式确认在线测试才会提交任务。已受理仅表示排队或合并，页面短时轮询本地任务状态，之后可点“刷新状态”。
5. [来源详情](src/admin/sources/PlanPanel.vue)仅接受与当前配置哈希匹配的服务端在线验证结果。发布后首次启用需单独确认。发布到已启用的计划、启用或恢复计划可能触发真实访问。配置生效与场次通过首审分别显示。调度区按草稿和生效地址展示访问状态，倒计时依据服务端允许时间与浏览器时钟计算，最终由服务端判定。

[单元测试](tests/sources.test.ts)覆盖配置合并、授权、测试凭据和冷却边界。[浏览器测试](tests/sources.spec.ts)使用隔离接口检查上传、模板更新、并发冲突、任务状态、发布与限频。测试不访问考试机构网站。
