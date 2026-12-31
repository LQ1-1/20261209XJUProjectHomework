# ExamTracker Day 5 交付回归记录 · 2026-12-27

本记录对应本地分支 `LDY` 的第 5 天收尾：补齐操作手册、同步 HTML 手册、核对文档与代码，并在本机执行前端与后端回归。记录只写实际执行结果；真实模型验收和真实来源接入仍保持阻塞/待实测，未以模拟数据替代。

**2026-12-29 追加**　第 8 节记录合并 `origin/main`（Chrome 采集、Goethe 多地区模板、重新匹配）后的回归；第 1–7 节保持 2026-12-27 的原记录。

## 1. 交付内容与提交范围

| 范围 | 内容 | 状态 |
|---|---|---|
| B02 身份认证与权限管理 | 管理员初始化、会话与 CSRF、两级角色、账户新增/启停/重置、强制改密；前端登录、改密、账户管理与后台权限隔离 | 已完成并纳入回归 |
| F04 AI Rezeption 交互 | 公开对话页 `/ai-rezeption`、澄清/场次卡片/考点卡片/空结果/超范围/重置/闲聊、5+5 分页去重、失败重试与筛选跳转、会话恢复、历史对话侧栏与搜索、考点–考试关联维护界面 | 已完成；真实模型验收待实测 |
| F05 登录与账户管理（前端） | 登录页、首次改密、账户管理、修改密码；后台菜单按角色显示 | 已完成并纳入回归 |
| F06 审核与运维（前端） | 管理后台简化两批：分组导航、场次首屏、审核差异展示、仪表盘待办/异常/日志跳转、日志默认与高级筛选、单链接来源提交与来源状态 | 已完成并纳入回归 |
| 文档 | `ExamTracker操作手册.md/html` 更新至 V13 与 AI Rezeption；`Frontend/README.md`、`Backend/README.md` 同步导航、来源接入与迁移说明；本记录 | 本次提交 |

> 说明：Day 5 未新增业务表或接口。数据库迁移仍为 V1–V13；V13 为 `center_exam_association`，随 AI Rezeption 考点关联维护交付。

## 2. 本机环境

| 项目 | 实际值 |
|---|---|
| 仓库 | `D:\ExamSystem\20261209XJUProjectHomework`，分支 `LDY`，基线 `543e706` |
| 时间 | 2026-12-27（Asia/Shanghai） |
| 操作系统 | Windows（PowerShell / Git Bash） |
| JDK | 21.0.8（Microsoft Build 21.0.8+12-LTS） |
| Node.js / npm | v24.11.1 / 11.6.2 |
| 浏览器 | Microsoft Edge 159.0.4402.78（未安装 Playwright Chromium） |
| 数据库 | 本机 MySQL 8 服务；Day 5 独立验证库 `examtracker_final_verify` |
| 已有验收库 | `examtracker_acceptance`（43 张表，最新迁移 V13，未在 Day 5 修改） |

## 3. 前端回归

工作目录：`Project/Workplace/Frontend`。浏览器测试使用 `PLAYWRIGHT_CHANNEL=msedge`，Vite 由 Playwright 在 `http://127.0.0.1:5176` 自动启动。

| 命令 | 结果 |
|---|---|
| `npm test` | **64 通过，0 失败**（10 个测试文件；含 13 条 AI Rezeption 验收判定单元测试、64 项含新增的原因映射/审核差异/清除筛选用例） |
| `npm run build`（`vue-tsc --noEmit && vite build`） | **通过**，无类型错误 |
| `npx playwright test`（全量） | **63 通过**，0 失败：`admin` 8、`associations` 4、`exams` 4、`operations` 11、`rezeption` 9、`schedule` 8、`sources` 11 |

本轮前端覆盖要点：

- 后台分组导航、仅 6 个顶层入口、超级管理员专属入口对普通管理员不可见；375px 无横向滚动。
- 场次列表场次状态与发布状态分开展示；仅筛选后出现「重置」；窄屏编辑按钮可见。
- 待审核列表摘要与原因本地化；详情先展示「需要判断的差异」，保留完整记录；409 保留输入并提示刷新。
- 仪表盘待办与采集异常、原因本地化、跳转按计划过滤的采集日志；日志页「清除筛选」清空全部条件。
- 单链接添加来源：正常建草稿、重复置顶、无模板待核验、非 Goethe 与 CN 范围拒绝；手机端仅一个输入框。
- AI Rezeption：澄清、5 张卡片与加载更多、考点分组、空结果/超范围/重置、失败重试与筛选跳转、刷新恢复、历史侧栏切换/搜索/删除/清空/窄屏抽屉。

## 4. 后端回归

工作目录：`Project/Workplace/Backend`。独立库 `examtracker_final_verify` 于本轮新建，仅用于验证，未连接业务库；`examtracker_acceptance` 未改动。

实际执行命令（变量仅在当前进程生效，密钥未写入仓库）：

```powershell
# 先创建独立空库 examtracker_final_verify
$env:EXAMTRACKER_TEST_DB='true'
$env:EXAMTRACKER_COLLECTION_ENABLED='false'
$env:EXAMTRACKER_DB_URL='jdbc:mysql://127.0.0.1:3306/examtracker_final_verify'
$env:EXAMTRACKER_DB_USERNAME='root'
$env:EXAMTRACKER_DB_PASSWORD='<本机密码>'
$env:SUPER_ADMIN_USERNAME='final_verify_owner'
$env:SUPER_ADMIN_PASSWORD='<测试口令>'
.\mvnw.cmd -B verify
```

结果：

```text
Tests run: 138, Failures: 0, Errors: 0, Skipped: 5
BUILD SUCCESS
```

- 跳过项属于显式条件：`LocalGemmaTurnTest` 4 条（需本机 Ollama 且 `EXAMTRACKER_TEST_OLLAMA=true`，本机未安装/未启动 Ollama）、`BerlinScheduleTest` 1 条（需 `berlin.sample` 样本属性）。跳过不代表失败，也不代表真实模型验收通过。
- 含 `DatabaseBootstrapTest`（时区、默认参数、Flyway 幂等）、`AdminAccessTest`（两级权限）、`SourceIntakeTest`（单链接建草稿/重复/无模板/范围拒绝）、`AssociationTest` / `CenterProofTest`（考点关联与证据）、`TurnTest` 与 `LocalIntentModelTest`（用 HTTP 桩验证模型适配契约），以及 B06–B08 采集/解析/审核/清理等隔离集成测试。
- 依赖解析：本机 Maven 仓库缺少 `surefire-junit-platform:3.5.6`，离线 `-o` 无法运行测试；首次联网补齐后通过。后续可继续离线执行。

## 5. 真实接入与真实模型验收状态（未改变）

| 项目 | 当前状态 | 说明 |
|---|---|---|
| 真实 Goethe / IELTS 来源接入 | **待验证** | 仓库无获准的真实来源授权与在线测试记录；来源模板仅通过隔离样本验证，不得用模拟数据覆盖验收记录。 |
| AI Rezeption 真实模型验收（Gemma 4 / Ollama） | **阻塞（待实测）** | 本机无 Ollama 与本地模型；未运行 `acceptance/live.ts`；40 条用例通过数、冷启动、预热后 P95 与 3 秒占比均无实测值。 |
| 浏览器真实后端联调 | 本轮未做 | 前端 Playwright 使用隔离接口路由；真实会话 Cookie、HTTPS 与数据库写入需独立环境另行联调。 |
| 管理后台部署验收 | 待部署 | 本记录验证构建、单元、浏览器隔离回归和交付文档；上线前按操作手册 12.1 节在目标环境复核。 |

AI Rezeption 验收继续按 [AI_REZEPTION_ACCEPTANCE.md](AI_REZEPTION_ACCEPTANCE.md) 执行与回填；本次仅确认固定用例、判定逻辑、执行器与文档存在且单元测试通过，不改变「阻塞/待实测」结论。

## 6. 复现方式

```powershell
# 前端
cd Project\Workplace\Frontend
npm test
npm run build
$env:PLAYWRIGHT_CHANNEL = 'msedge'
npx playwright test

# 后端（务必使用独立空测试库）
cd ..\Backend
$env:EXAMTRACKER_TEST_DB = 'true'
$env:EXAMTRACKER_COLLECTION_ENABLED = 'false'
$env:EXAMTRACKER_DB_URL = 'jdbc:mysql://127.0.0.1:3306/<独立测试库>'
$env:EXAMTRACKER_DB_USERNAME = '<测试账号>'
$env:EXAMTRACKER_DB_PASSWORD = '<测试密码>'
$env:SUPER_ADMIN_USERNAME = '<初始化管理员名>'
$env:SUPER_ADMIN_PASSWORD = '<初始化密码>'
.\mvnw.cmd -B verify
```

## 7. 交接说明

- 本地分支 `LDY` 提交后由负责人推送；不要直接修改或推送 `main`。
- `examtracker_final_verify` 是本次验证临时库，可按需删除；`examtracker_acceptance` 保留给 AI 真实验收使用，重新运行前按记录执行 `seed.sql`。
- 真实模型接入后：启动 Ollama 与后端 → 重新执行 `acceptance/seed.sql` → 按验收记录第 4 节运行浏览器执行器并回填第 5 节；通过数不足或阻塞项照实记录。

## 8. 2026-12-29 合并 origin/main 回归

为同步 `main` 的 Chrome 采集、Goethe 多地区模板与单链接重新匹配，将 `origin/main` 合并进 `LDY`（合并提交 `8f50df0`，自动合并、无冲突），并于同日以 `9078ec7` 恢复按授权天数计算 URL 冷却。第 1–7 节保持 2026-12-27 的记录不变。

### 8.1 合并范围

| 范围 | 内容 |
|---|---|
| 后端采集 | `ChromeTransport` / `ChromeDocument` 统一处理在线测试、立即采集、定时任务和分页请求；来源在线测试、采集与诊断码 `BROWSER_UNAVAILABLE`、`ACCESS_DENIED`、`GOETHE_NO_SCHEDULE`、`UNRESOLVED_LOCATION`、`STRUCTURE_CHANGED` |
| Goethe 多地区 | `GoetheExamPage` 按官网单等级页面匹配 `goethe.zertifikat.<国家小写代码>`；`GoetheDates` 读取 schema.org JSON-LD，只收录成人整场考试；柏林 B1 与新加坡保留固定模板 |
| 重新匹配 | `SourceIntake` 对无计划链接重新匹配模板；前端来源列表新增「重新匹配模板」，只生成停用草稿，不替换已有计划、不发起请求 |
| 前端 | 来源页多地区模板、重新匹配、Chrome 获取方式与诊断提示；样本预览区分无日程与跨日记录；新增 5 条 `sources` 浏览器用例 |
| 文档 | 操作手册、简明手册、`GOETHE.md`、前后端 README 补充 Chrome 环境要求、多地区模板、重新匹配与诊断排查；HTML 手册同步 |

### 8.2 回归结果

| 范围 | 命令 | 结果 |
|---|---|---|
| 前端单元 | `npm test` | **64 通过，0 失败** |
| 前端构建 | `npm run build` | **通过**，无类型错误 |
| 浏览器 | `npx playwright test`（`PLAYWRIGHT_CHANNEL=msedge`） | **68 通过，0 失败**；较 Day 5 增加 5 条 `sources` 用例 |
| 后端 | `.\mvnw.cmd -B verify`，独立库 `examtracker_cooldown_fix` | **151 测试，0 失败，0 错误，6 跳过，BUILD SUCCESS** |

- 跳过项：`LocalGemmaTurnTest` 4 条（需本机 Ollama 且 `EXAMTRACKER_TEST_OLLAMA=true`）、`BerlinScheduleTest` 1 条（需 `berlin.sample`）、`ChromeTransportTest` 浏览器用例 1 条（需 `-Dcollection.browser.test=true` 与本机 Chrome，本机未安装 Chrome）。跳过不代表失败，也不代表真实模型或 Chrome 真实验收通过。
- 合并后首次回归出现 6 失败、1 错误（共 151 测试）：`main` 的演示提交 `72a85e3` 将 URL 冷却固定为 10 秒，而 `DispatchMapper` 的候选、预占和飞行中合并 SQL 仍按授权天数计算，且测试按天断言。`9078ec7` 恢复 `RequestGate`、`DispatchService`、`CollectionWorker` 的 `minimumDays` 冷却计算后，全部通过；该行为与 D052 及操作手册第 8.3 节一致。
- 合并未改动数据库迁移，仍为 V1–V13。验证库 `examtracker_cooldown_fix` 为临时空库，未连接业务库；`examtracker_acceptance` 未改动。
- 真实接入状态不变：真实 Goethe / IELTS 来源待验证；AI Rezeption 真实模型验收仍阻塞；本机无 Chrome，Chrome 浏览器用例与真实站点在线测试未执行，需在具备 Chrome、图形桌面和已授权来源的环境另行完成。

### 8.3 复现方式

```powershell
# 前端
cd Project\Workplace\Frontend
npm test
npm run build
$env:PLAYWRIGHT_CHANNEL = 'msedge'
npx playwright test

# 后端（新建独立空库 examtracker_cooldown_fix）
cd ..\Backend
$env:EXAMTRACKER_TEST_DB = 'true'
$env:EXAMTRACKER_COLLECTION_ENABLED = 'false'
$env:EXAMTRACKER_DB_URL = 'jdbc:mysql://127.0.0.1:3306/examtracker_cooldown_fix'
$env:EXAMTRACKER_DB_USERNAME = '<测试账号>'
$env:EXAMTRACKER_DB_PASSWORD = '<测试密码>'
$env:SUPER_ADMIN_USERNAME = '<初始化管理员名>'
$env:SUPER_ADMIN_PASSWORD = '<初始化密码>'
.\mvnw.cmd -B verify
```

Chrome 采集条件验证（需本机已安装 Chrome）：

```sh
./mvnw -Dcollection.browser.test=true -Dtest=ChromeTransportTest test
```
