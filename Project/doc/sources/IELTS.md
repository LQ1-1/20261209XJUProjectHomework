# IELTS 来源调查 · 2026-12-13

**B10 调查阶段，尚未启用。** [IELTS 官方考点目录](https://ielts.org/test-centres) 提供国家或地区、城市及考试选项筛选。[官方报名指南](https://ielts.org/take-a-test/booking-your-test) 提供报名路径。目录可用来定位考点，无法据此认定某地在某日举行考试。

| 核验项 | 结论 |
|---|---|
| 地区 | 由管理员选择。先核对目标国家及城市的考点页，不遍历全球目录。 |
| 字段 | 品牌及地点可用于确认范围。具体日期和报名入口须核对目标考点或授权平台。未确认报名开始日期时保留未知。 |
| 接入条件 | 官方日程 API、静态 HTML 的覆盖范围、具体路径的自动访问、提取、存储与再发布权限均未确认。 |
| 验收 | 记录实际来源地址、权限依据与适用范围。仅有预约入口或无具体考试日期时不建立场次。真实在线测试及首次批量审核通过后才展示。 |

未启用任何国家，未请求登录后信息。不得将考点目录当成正式报名地址，也不得把未选择国家时的空目录当成该国暂无场次的证据。

## 2026-12-16 复核

[考点目录](https://ielts.org/test-centres)仍需选择国家或地区，可继续按城市定位。[考试类型说明](https://ielts.org/take-a-test/test-types)分别列出 IELTS Academic 和 IELTS General Training。两者可使用[可选名称规则](../../Workplace/Backend/README.md#b10-来源接入核对)。仅在确认字段属于这两种考试时使用简写，避免把 UKVI 等其他选项合并。

[IELTS.org 版权声明](https://ielts.org/legal/ielts-copyright-and-trade-mark-statement)说明在其他网站重新发布该站材料须取得书面许可，提交申请本身不构成许可。其他运营方须另查其条款。

### 新加坡候选来源

用户已指定新加坡。暂选 [IDP Singapore 考试日程](https://ielts.idp.com/singapore/test-dates/singapore) 的 One Raffles Place 考点。公开检索摘要可见场次总数、日月和不同考试类型，未能从摘要确认年份或原始 HTML 结构。[British Council Singapore](https://www.britishcouncil.sg/exam/ielts/dates-fees-locations) 可作后续人工核查入口。

[候选模板](../../Workplace/Backend/src/main/resources/templates/datasource/ielts/sg.yaml)分别匹配 IELTS Academic 和 IELTS General Training，排除 UKVI 与 Life Skills。假定完整静态页面提供逐场的 `time[datetime]`，日期格式为 `yyyy-MM-dd`，可核对总数。无明确年份、仅部分场次或需要前端动态加载时停止。需要获准的完整样本确认这些假设，并核实考点字典名称。

[IDP 使用声明](https://ielts.idp.com/singapore/legal-notices)需按实际使用方式复核。具体考试类型、自动访问、提取、存储及公开展示依据尚未确认。未启用采集，在线测试、首批审核和公开查询待验。
