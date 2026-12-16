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
