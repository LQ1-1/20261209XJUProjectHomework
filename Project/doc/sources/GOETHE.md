# Goethe 来源调查 · 2026-12-13

**B10 调查阶段，尚未启用。** [Goethe 官方考试规则第 4、5 节](https://www.goethe.de/resources/files/pdf343/pruefungsordnung-v2025.pdf#page=7) 将考试日期及报名安排关联到具体考试中心。可从[官方考试页面](https://www.goethe.de/en/spr/prf.html)定位目标中心，再确认当地公开日程与报名渠道。

| 核验项 | 结论 |
|---|---|
| 地区 | 管理员选定国家后按中心核查。一个中心的日期与规则不能推广到该国其他城市。 |
| 字段 | [官方日程 PDF 示例](https://www.goethe.de/resources/files/pdf360/sprache-kultur-deutschland_261005_092958-v4.pdf#page=2) 可见按等级分组的考试日期及报名区间。仅提取报名起点，年份、地点、批次须有明确上下文。 |
| 接入条件 | 优先寻找获准的 HTML 或 JSON。PDF 只作为格式调查依据，未实现 PDF 解析。公开日程 API、访问、存储和再发布许可尚未确认。 |
| 验收 | 确认中心页面及发布权限。核实等级和日期分组，避免跨行误配。按来源、国家、规则完成真实测试和首审。 |

没有将示例日程写入数据库。不得为仅有模糊月份或未确认的城市生成场次。后续接入前重新核对规则有效版本和实际来源条款。

## 2026-12-16 复核

[官方考试目录](https://www.goethe.de/en/spr/prf.html)提供按国家查找考试中心的入口，日期和报名问题需向具体中心核实。页面区分等级、成人或青少年版本及部分考试的独立模块。仅当一行明确对应完整考试且名称只含证书名及单一等级时，才使用[组合标题规则](../../Workplace/Backend/README.md#b10-来源接入核对)。不同版本、模块或共用日期分组需要按来源单独核验。

### 新加坡候选来源

用户已指定新加坡。候选为 [Goethe-Institut Singapore 考试日程](https://www.goethe.de/ins/sg/en/kur/prf/anm.html)。页面区分常规证书、青少年考试及其他考试。常规证书按等级列出日期，括号内为报名截止日期，不能用来推算报名开始日期。按需安排的等级没有明确日期时跳过。

[候选模板](../../Workplace/Backend/src/main/resources/templates/datasource/goethe/sg.yaml)仅处理常规证书。要求六个等级标题可辨认，按标题划定范围，报名地址只有在归属明确时才提取。暂按 Singapore 城市和 Goethe-Institut Singapore 考点匹配。真实 HTML 的标题、列表层级及链接归属仍须用获准样本核实。

仅核对了公开信息。具体等级、自动访问、提取、存储及公开展示依据尚未确认。未启用采集，在线测试、首批审核和公开查询待验。

### 多地区单一等级页面（2026-12-29 并入）

2026-12-29 从 `main` 合并多地区模板与 Chrome 采集。

- 固定网址优先匹配：新加坡整页 `goethe.sg.dates`，柏林 B1 页面 `goethe.de.berlin.b1`。
- 其他官网单一等级页面按路径匹配 `goethe.zertifikat.<国家小写代码>`，仅接受 `https://www.goethe.de/ins/<国家>/<语言>/…/prf/` 下的 A1 至 C2 页面（含移动版、`ort/城市/`、`gzsd1`、`gzsd2`），中国地区除外。请求地址始终取登记的官方引用地址；带查询参数、PDF 和一般介绍页不匹配。
- 通用模板解析 HTML 内 schema.org JSON-LD 的 ItemList 与 EducationEvent，只收录明确标明的成人整场考试；青少年考试不导入。考试日期按考试地点当地日期，保留跨日范围与不同考点的同日场次。
- 尚未建立计划的「待核验」链接可在「来源与采集」点「重新匹配模板」，匹配成功只生成停用草稿，不替换已有计划、不发起外站请求。

合并后的验证仅覆盖隔离样本和单元测试：[GoetheDatesTest](../../Workplace/Backend/src/test/java/com/examtracker/datasource/adapter/GoetheDatesTest.java)、[GoetheScheduleTest](../../Workplace/Backend/src/test/java/com/examtracker/GoetheScheduleTest.java)、[SourceIntakeTest](../../Workplace/Backend/src/test/java/com/examtracker/datasource/SourceIntakeTest.java)。[英国模拟样本](../../Workplace/Backend/src/test/java/com/examtracker/GoetheScheduleTest.java)不是真实在线结果。真实访问、各国家页面结构、首批核验与公开展示仍待按 B10 单独核实；在线测试依赖本机 Chrome，见[操作手册](../ExamTracker操作手册.md#collect)与[后端说明](../../Workplace/Backend/README.md#通过-chrome-获取考试日程)。
