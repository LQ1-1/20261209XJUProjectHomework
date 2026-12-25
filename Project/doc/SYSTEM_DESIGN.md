# ExamTracker 系统设计规格说明书

> System Design Specification (SDS)

| 项目         | 内容                                                  |
| ------------ | ----------------------------------------------------- |
| 项目名称     | ExamTracker（暂定）                                   |
| 英文全称     | Global Examination Information & Registration Tracker |
| 中文名称     | 全球考试信息聚合与报名追踪系统                        |
| 文档版本     | v1.0.0                                                |
| 创建日期     | 2026-12-13                                            |
| 文档状态     | Draft                                                 |
| 系统架构     | Modular Monolith（模块化单体架构）                    |
| 服务范围     | 全球公开考试                                          |
| 初期服务范围 | 语言能力考试                                          |

---

# 1. 项目概述（Project Overview）

## 1.1 项目背景

目前，各类考试的信息分散在不同考试组织机构、
授权考试中心、教育机构及政府部门的网站中。

不同考试机构的信息发布方式存在较大差异，包括：

- 官方网站
- 在线报名平台
- PDF 考试计划
- Excel / CSV 文件
- 公开 API
- 新闻公告
- 电子邮件
- 在线日历

用户需要主动访问不同网站，以获取考试日期、
报名时间、考试城市及报名方式等信息。

缺乏统一的信息获取渠道，容易导致用户：

- 错过考试报名时间。
- 无法及时获取新发布的考试安排。
- 难以比较不同城市的考试场次。
- 难以同时规划多种考试。
- 重复访问多个考试机构的网站。
- 难以管理个人考试日程。

本项目旨在建立一个统一、可靠、可扩展且合规的
公开考试信息聚合与报名追踪系统。

## 1.2 项目定位

ExamTracker 是一个独立的第三方公开考试信息平台。

系统负责收集、整理、展示及追踪公开考试信息，
并为用户提供考试规划和报名提醒服务。

系统不直接参与考试报名、考试支付、考位分配、
身份验证及考试组织活动。

用户最终通过考试组织方提供的官方渠道完成报名。

## 1.3 项目愿景

One Platform. All Exams.

通过统一的数据标准与技术架构，使用户能够在一个
平台中查询、订阅和规划不同国家、地区及类别的考试。

## 1.4 核心设计原则

- Legality：合法合规。
- Accuracy：数据准确。
- Transparency：信息来源透明。
- Extensibility：系统可扩展。
- Reliability：服务可靠。
- Privacy：保护个人隐私。
- Independence：保持平台独立性。
- Data Minimization：最小化数据采集。
- Human Verification：必要时进行人工核验。
- Official Source First：优先使用官方信息来源。

---

# 2. 项目服务范围（Project Scope）

## 2.1 支持的考试类别

系统底层不针对某一种特定考试进行设计。

| Category Code    | 考试类别         | 示例                                       |
| ---------------- | ---------------- | ------------------------------------------ |
| LANGUAGE         | 语言能力考试     | IELTS、TOEFL、Goethe、telc、TestDaF、TOPIK |
| ADMISSION        | 升学考试         | SAT、ACT、GRE、GMAT                        |
| PROFESSIONAL     | 职业资格考试     | CPA、CFA、ACCA、PMP                        |
| IT_CERTIFICATION | 信息技术认证     | AWS、Cisco、Oracle、Microsoft              |
| GOVERNMENT       | 政府及公务员考试 | 国家公务员考试、地方公务员考试             |
| EDUCATION        | 教育资格考试     | 教师资格考试                               |
| LEGAL            | 法律资格考试     | 法律职业资格考试                           |
| VOCATIONAL       | 职业技能考试     | 电工、机械、工业技能认证                   |
| MEDICAL          | 医疗资格考试     | 医师、护士资格考试                         |
| OTHER            | 其他公开考试     | 其他符合系统接入条件的考试                 |

以上考试仅代表系统计划支持的类别，
不代表已经获得相应的数据访问或再发布授权。

## 2.2 第一阶段支持的考试

MVP（Minimum Viable Product）阶段优先考虑：

- Goethe-Zertifikat
- TestDaF
- TOPIK
- IELTS
- TOEFL
- telc

具体接入顺序取决于：

- 数据公开程度。
- 数据采集权限。
- 数据再发布权限。
- 数据结构稳定性。
- 数据获取成本。
- 用户需求程度。

任何考试在未完成数据源合规审查之前，
不得进入生产环境的自动采集流程。

## 2.3 系统允许采集的数据

系统仅采集实现考试信息查询与报名规划所需的数据。

### 核心业务字段

| Field                | 中文名称     | 说明                     |
| -------------------- | ------------ | ------------------------ |
| exam_name            | 考试名称     | 官方考试名称             |
| exam_date            | 考试日期     | 官方公布的考试日期       |
| registration_start   | 报名开始日期 | 官方公布的报名开放时间   |
| city                 | 考试城市     | 考试举办城市             |
| registration_url     | 报名网址     | 官方报名入口             |
| registration_address | 报名地址     | 线下报名地点，适用时填写 |
| registration_method  | 报名方式     | 线上、线下、邮件等方式   |

### 辅助业务字段

| Field              | 中文名称         |
| ------------------ | ---------------- |
| registration_end   | 报名截止时间     |
| exam_category      | 考试类别         |
| exam_level         | 考试等级         |
| organizer          | 考试组织方       |
| country_code       | 国家或地区代码   |
| examination_center | 考试中心         |
| timezone           | 时区             |
| schedule_type      | 考试日程类型     |
| source_url         | 原始信息来源     |
| published_at       | 官方信息发布时间 |
| last_checked_at    | 最后检查时间     |
| last_verified_at   | 最后核验时间     |
| updated_at         | 数据更新时间     |

辅助字段仅在业务需要且允许获取时采集。

## 2.4 系统禁止采集的数据

系统不得主动采集：

- 考生姓名。
- 考生身份证件号码。
- 考生护照信息。
- 考生联系方式。
- 考生个人报名记录。
- 考生成绩。
- 考生考试证书。
- 考试机构的登录凭证。
- 登录后的内部报名数据。
- 未公开的考试试题。
- 未公开的考试答案。
- 实时剩余考位。
- 考试机构内部业务数据。
- 考试机构的商业秘密。
- 与系统业务无关的个人信息。

系统不得以公开考试信息聚合为理由扩大采集范围。

## 2.5 系统不提供的功能

- 自动报名。
- 自动支付。
- 自动抢占考位。
- 实时考位监控。
- 代替用户登录考试机构。
- 验证码绕过。
- 访问权限绕过。
- 考生身份验证。
- 考试机构账户托管。
- 考试成绩查询。
- 考试证书验证。
- 完整转载考试公告及官方教材。

---

# 3. 法律与合规要求（Legal and Compliance）

## 3.1 基本法律原则

网络爬虫本身是一种数据获取技术。

其合法性取决于：

- 数据来源。
- 数据性质。
- 数据访问方式。
- 数据采集范围。
- 数据采集频率。
- 数据保存方式。
- 数据再发布方式。
- 数据商业使用方式。
- 适用司法管辖区。
- 网站服务条款。
- 数据权利人的授权情况。

公开可访问的数据不自动等同于：

- 可自由采集的数据。
- 可自由复制的数据。
- 可自由再发布的数据。
- 可自由商业使用的数据。

上述权限应分别进行审查。

## 3.2 事实性信息与著作权

考试名称、考试日期、报名时间、考试城市等
信息通常具有事实性信息的性质。

单独的客观事实通常不属于著作权保护的表达内容。

但是，下列内容可能受到法律保护：

- 官方公告的原创文字表达。
- 网页设计及排版。
- 原创图片。
- 官方标志及商标。
- 数据库的原创选择和编排。
- 符合保护条件的数据库。
- 官方报名指南的完整表达。

系统应提取必要事实，并使用自身的数据结构重新组织。

系统不应直接复制：

- 完整官方网站。
- 完整考试公告。
- 官方品牌视觉设计。
- 官方数据库的全部或实质性内容，
  除非具有适当的法律依据或授权。

标注信息来源不能自动替代数据使用授权。

## 3.3 中国大陆法律

### 3.3.1 中华人民共和国数据安全法

重点参考第三十二条。

系统应通过合法、正当的方式获取数据，
不得以窃取或其他非法方式获取数据。

数据收集及使用应符合适用法律规定的目的和范围。

官方法律来源：

https://www.cac.gov.cn/2021-06/11/c_1624994566919140.htm

### 3.3.2 中华人民共和国反不正当竞争法

重点参考2025年修订版本第十三条。

系统不得以欺诈、胁迫、规避或破坏技术管理措施等
不正当方式获取、使用其他经营者合法持有的数据，
损害其他经营者的合法权益并扰乱市场竞争秩序。

官方法律来源：

https://www.spp.gov.cn/tt/202506/t20250627_699860.shtml

### 3.3.3 其他适用法律

根据实际运营方式，还应评估：

- 中华人民共和国著作权法。
- 中华人民共和国个人信息保护法。
- 中华人民共和国网络安全法。
- 中华人民共和国民法典。
- 互联网信息服务相关管理规定。
- 数据跨境传输相关规定。

## 3.4 欧盟及德国法律

### 3.4.1 EU Database Directive

Directive 96/9/EC on the Legal Protection of Databases

重点参考 Article 7。

符合保护条件的数据库可能享有独立于著作权的
数据库权利（Sui Generis Database Right）。

数据库权利人可以限制未经授权的：

- 全部数据库内容提取。
- 实质性部分的数据提取。
- 实质性部分的数据再利用。
- 损害数据库正常利用或权利人合法利益的
  反复、系统性的小规模数据提取及再利用。

因此，即使单条考试日期属于事实性信息，
也不代表完整的考试数据库可以自由复制。

官方法律来源：

https://eur-lex.europa.eu/eli/dir/1996/9/oj

### 3.4.2 德国相关法律

根据具体业务，应评估：

- Urheberrechtsgesetz（UrhG）。
- Gesetz gegen den unlauteren Wettbewerb（UWG）。
- Allgemeine Geschäftsbedingungen（AGB）。
- 欧盟相关数据及数字服务法规。

### 3.4.3 GDPR

General Data Protection Regulation

系统不采集第三方考生个人信息。

但是，如果平台自身提供账户注册、邮件提醒、
用户订阅及个人考试规划等服务，
仍可能处理平台用户的个人信息。

因此，需要根据 GDPR 的适用范围评估：

- 个人信息处理的合法依据。
- 用户隐私政策。
- 数据最小化。
- 用户数据删除。
- 数据保留期限。
- 数据访问权限。
- 数据跨境传输。
- 用户数据访问及更正权利。

官方法律来源：

https://eur-lex.europa.eu/eli/reg/2016/679/oj

## 3.5 美国法律

根据美国版权局的说明，客观事实本身一般不受
著作权保护，但事实的原创表达及编排可能受到保护。

官方来源：

https://www.copyright.gov/help/faq/faq-protect.html

根据实际数据获取及商业运营方式，还应评估：

- Copyright Act。
- Computer Fraud and Abuse Act（CFAA）。
- 网站使用协议。
- 商标及不正当竞争相关法律。
- 适用的联邦及州级隐私法律。

## 3.6 其他司法管辖区

接入日本、韩国、英国、加拿大、澳大利亚等
国家或地区的数据源时，应单独评估当地法律。

本系统不存在适用于全球所有网站的统一采集许可。

服务器所在国家也不必然决定全部适用法律。

应结合运营主体、数据权利人、服务对象及
数据处理活动所在地进行判断。

## 3.7 网站服务条款

每一个数据源接入前必须审查：

- Terms of Service（ToS）。
- Terms of Use（ToU）。
- Acceptable Use Policy（AUP）。
- Copyright Notice。
- Data Licensing Policy。
- API Terms。
- robots.txt。
- 数据使用授权协议。
- 其他与数据采集相关的限制。

需要分别确认：

1. 是否允许自动化访问。
2. 是否允许数据提取。
3. 是否允许数据存储。
4. 是否允许公开再发布。
5. 是否允许商业使用。
6. 是否存在访问频率限制。
7. 是否存在数据保留期限。
8. 是否存在署名及来源标注要求。
9. 是否允许向其他第三方提供数据。

## 3.8 Robots Exclusion Protocol

系统应遵循 RFC 9309 定义的 Robots Exclusion Protocol。

官方技术规范：

https://www.rfc-editor.org/rfc/rfc9309.html

robots.txt 是网站向自动化程序声明访问规则的机制，
但其规则本身不是法律意义上的访问授权。

以下原则必须明确：

- Allow 不等于获得数据使用授权。
- Disallow 不自动等于访问行为构成犯罪。
- 不存在 robots.txt 不代表允许任意采集。
- robots.txt 不能替代网站服务条款。
- robots.txt 不能替代数据权利人的授权。

作为项目内部的保守合规策略，
系统默认不自动采集 robots.txt 禁止访问的路径。

若存在明确的特殊授权，
应由管理员审核并记录授权适用范围。

robots.txt 无法读取且无法确定访问规则时，
系统应暂停相关自动化采集并等待审查。

## 3.9 禁止的技术行为

数据采集程序不得：

- 绕过验证码。
- 绕过登录权限。
- 绕过访问控制。
- 破解加密接口。
- 使用未经授权的身份凭证。
- 使用代理 IP 规避封禁。
- 伪装身份以突破访问限制。
- 使用未获许可的内部接口。
- 恶意提高访问频率。
- 对目标网站造成服务压力。
- 规避网站明确设置的技术管理措施。
- 在收到有效停止采集通知后继续违规采集。

系统不得以浏览器自动化技术替代必要的数据授权。

## 3.10 数据源授权状态

每种权限应分别记录。

PermissionStatus:

- ALLOWED
- PROHIBITED
- UNKNOWN

SourceApprovalStatus:

- PENDING_REVIEW
- APPROVED
- REJECTED
- SUSPENDED
- EXPIRED

权限类型：

- AUTOMATED_ACCESS
- DATA_EXTRACTION
- DATA_STORAGE
- PUBLIC_REDISTRIBUTION
- COMMERCIAL_USE
- THIRD_PARTY_API_DISTRIBUTION

ALLOWED 可以基于明确授权、适用许可证，
或经过记录和审核的其他合法依据确定。

UNKNOWN 不得自动转换为 ALLOWED。

## 3.11 数据源合规管理模型

DataSourcePolicy:

    id
    source_id
    automated_access_permission
    extraction_permission
    storage_permission
    redistribution_permission
    commercial_use_permission
    api_distribution_permission
    terms_url
    robots_url
    license_name
    permission_reference
    legal_basis
    applicable_jurisdictions
    approved_paths
    approved_fields
    min_request_interval
    max_concurrent_requests
    retention_limit
    attribution_requirement
    reviewed_by
    reviewed_at
    expires_at
    next_review_at
    approval_status

## 3.12 数据源审核流程

    新增数据源
        |
        v
    验证官方来源及运营主体
        |
        v
    检查服务条款与 robots.txt
        |
        v
    评估数据访问及使用权限
        |
        v
    检查适用法律与授权范围
        |
        v
    管理员审核
        |
        +--> APPROVED
        |       |
        |       v
        |    启用授权范围内的采集
        |
        +--> REJECTED
        |       |
        |       v
        |    禁止自动采集
        |
        +--> PENDING_REVIEW
                |
                v
             申请授权或进一步审核

合规审核未通过的数据源，
不得进入生产环境的自动化采集任务。

## 3.13 数据再发布要求

每一条公开考试记录应包含：

- 官方考试名称。
- 考试组织方。
- 官方信息来源。
- 官方报名入口。
- 信息最后检查时间。
- 必要的数据状态说明。

系统应明确声明：

ExamTracker 为独立第三方信息平台，
与考试机构不存在默认的官方合作关系。

系统提供的信息仅供考试规划参考，
最终考试安排及报名要求以考试组织方为准。

## 3.14 商标使用

系统可以在合理识别考试的必要范围内，
使用考试的官方名称。

不得未经许可：

- 使用官方 Logo 作为自身品牌标志。
- 模仿官方报名网站。
- 暗示不存在的官方合作关系。
- 宣称拥有考试机构官方授权。
- 使用可能造成用户混淆的品牌设计。

具体商标使用仍需结合适用法律进行评估。

## 3.15 投诉与数据下架机制

系统应提供：

- 数据权利人投诉渠道。
- 数据纠错渠道。
- 数据删除申请渠道。
- 数据源停止采集功能。
- 数据再发布权限撤销功能。
- 数据源紧急禁用开关。

收到有效权利投诉或授权撤销通知后，
应及时审核并采取必要措施。

## 3.16 法律声明

本章节为项目初步合规设计规范，
不构成正式法律意见。

正式公开运营及商业化之前，
应根据实际运营地区、数据来源和业务模式
进行独立的法律审查。

---

# 4. 功能需求（Functional Requirements）

## 4.1 考试信息查询

FR-001

用户应能够按照以下条件查询考试：

- 考试名称。
- 考试类别。
- 考试等级。
- 国家或地区。
- 考试城市。
- 考试日期范围。
- 报名开放日期范围。
- 报名方式。
- 考试组织方。

## 4.2 考试详情

FR-002

系统应展示：

- 考试名称。
- 考试日期。
- 报名开始时间。
- 报名截止时间（如已公布）。
- 考试城市。
- 考试中心（如已确认）。
- 报名方式。
- 官方报名地址。
- 官方信息来源。
- 最后检查及核验时间。

未公布的信息应明确显示为未知，
不得通过推测生成考试日期或报名时间。

## 4.3 考试订阅

FR-003

用户可以订阅：

- 指定考试。
- 指定考试等级。
- 指定国家。
- 指定城市。
- 指定考试中心。
- 指定考试日期范围。
- 指定类别的考试。

例如：

    Exam: Goethe-Zertifikat B1
    Country: China
    City: ALL
    Date Range: 2027-01-01 ~ 2027-06-30

## 4.4 报名提醒

FR-004

系统支持：

- 新考试场次发布提醒。
- 报名即将开始提醒。
- 报名正式开始提醒。
- 报名即将截止提醒。
- 考试日期变更提醒。
- 报名时间变更提醒。
- 考试取消提醒。
- 官方报名地址变更提醒。

默认提醒时间建议为：

- 提前7天。
- 提前3天。
- 提前1天。
- 提前1小时。
- 报名正式开始时。

仅在官方信息支持相应时间精度时发送提醒。

用户可以自定义提醒时间。

## 4.5 通知渠道

FR-005

初期支持：

- Email。
- 站内通知。

后续支持：

- iOS Push Notification。
- Android Push Notification。
- Telegram Bot。
- Web Push。
- Webhook。

## 4.6 考试日历

FR-006

系统应支持：

- 月历视图。
- 列表视图。
- 考试日期视图。
- 报名日期视图。
- 个人考试日程。
- ICS 文件导出。
- iCalendar 订阅。

## 4.7 用户提交新考试

FR-007

用户可以提交系统尚未收录的考试。

提交内容包括：

- 考试名称。
- 考试类别。
- 官方网站。
- 国家或地区。
- 考试组织方。
- 补充说明。

用户提交的新数据源不得直接触发服务器爬虫。

所有新数据源必须经过安全检查及合规审核。

## 4.8 信息纠错

FR-008

用户可以报告：

- 考试日期错误。
- 报名日期错误。
- 考试城市错误。
- 官方报名链接失效。
- 重复考试记录。
- 考试已经取消。
- 信息已经过期。

管理员核实后更新数据库，
并保留必要的变更记录。

## 4.9 管理后台

FR-009

管理后台应支持：

- 考试组织方管理。
- 考试类别管理。
- 考试类型管理。
- 考试中心管理。
- 考试场次管理。
- 数据源管理。
- 数据源合规审核。
- 采集任务管理。
- 数据人工审核。
- 数据修正。
- 通知任务管理。
- 用户反馈管理。
- 日志查询。
- 数据源紧急停用。

---

# 5. 非功能需求（Non-functional Requirements）

## 5.1 可扩展性

NFR-001

新增考试类别原则上不应要求修改核心业务架构。

新增考试机构应主要通过以下方式完成：

- 新增数据源。
- 新增数据源配置。
- 新增数据采集适配器。
- 新增解析规则。
- 新增考试类型及类别映射。

## 5.2 数据准确性

NFR-002

系统不得：

- 编造考试日期。
- 编造报名开始时间。
- 根据历史规律直接生成未来考试安排。
- 将未公布信息显示为已确认信息。
- 将采集失败理解为考试取消。
- 将页面无法访问理解为报名结束。

## 5.3 数据可追溯性

NFR-003

所有已发布考试信息必须能够追溯至：

- 数据来源。
- 采集时间。
- 解析规则版本。
- 数据核验状态。
- 最近一次修改记录。

## 5.4 性能要求

NFR-004

MVP 阶段建议性能目标：

| 指标                      | 目标      |
| ------------------------- | --------- |
| 常规查询 API P95 响应时间 | <= 500 ms |
| 普通考试详情查询 P95      | <= 300 ms |
| 核心查询服务可用性        | >= 99.5%  |
| 通知任务正常调度延迟      | <= 60 s   |
| 默认分页数量              | 20        |
| 最大分页数量              | 100       |

以上为设计目标，尚未经过压力测试。

第三方邮件投递时间不属于系统可完全控制的指标。

## 5.5 国际化

NFR-005

系统应支持：

- 多语言界面。
- Unicode 字符。
- 不同国家和地区。
- 不同时区。
- 不同日期显示格式。
- 多语言考试名称。
- 多语言搜索关键词。

初期界面语言：

- English。
- Simplified Chinese。

后续扩展：

- German。
- Traditional Chinese。
- Japanese。
- Korean。
- French。
- Spanish。

---

# 6. 技术选型（Technology Stack）

## 6.1 后端

| 技术               | 用途                     |
| ------------------ | ------------------------ |
| Java 21 LTS        | 后端开发语言             |
| Spring Boot        | 后端应用框架             |
| Spring MVC         | REST API                 |
| Spring Security    | 身份认证及访问控制       |
| MyBatis            | 数据库访问               |
| PostgreSQL         | 关系型数据库             |
| Flyway             | 数据库版本管理           |
| Jackson            | JSON 数据处理            |
| Jakarta Validation | 参数及数据校验           |
| Spring Scheduler   | 初期定时任务             |
| Quartz             | 复杂持久化任务调度，可选 |
| Maven              | 项目构建及依赖管理       |

## 6.2 数据采集

| 技术                | 用途                       |
| ------------------- | -------------------------- |
| Playwright for Java + Chrome | 获准的网页和 JSON 请求 |
| Jsoup               | HTML 解析                  |
| Apache PDFBox       | PDF 文本提取               |
| Apache POI          | Excel 文件解析             |
| Apache Commons CSV  | CSV 文件解析               |
| Jackson XML         | XML 解析                   |
| ical4j              | iCalendar 数据处理         |
| Tesseract OCR       | 图片及扫描文件识别，可选   |
| LLM API             | 非结构化数据辅助提取，可选 |

数据采集工具必须服从统一的合规访问控制。

## 6.3 前端

| 技术         | 用途         |
| ------------ | ------------ |
| Vue 3        | Web 前端框架 |
| TypeScript   | 前端开发语言 |
| Vite         | 前端构建     |
| Vue Router   | 页面路由     |
| Pinia        | 状态管理     |
| Axios        | HTTP 请求    |
| FullCalendar | 考试日历组件 |
| vue-i18n     | 多语言支持   |

## 6.4 移动端

移动端不属于 MVP 必需功能。

后续可选择：

- iOS：Swift / SwiftUI。
- Android：Kotlin / Jetpack Compose。
- 跨平台：Flutter。
- PWA：Progressive Web Application。

所有客户端使用统一的后端 REST API。

## 6.5 基础设施

| 技术           | 用途                         |
| -------------- | ---------------------------- |
| Linux          | 服务器操作系统               |
| Docker         | 应用容器化                   |
| Docker Compose | 初期服务编排                 |
| Nginx          | 反向代理及 HTTPS             |
| Git            | 版本控制                     |
| GitHub Actions | CI/CD                        |
| SMTP           | 邮件通知                     |
| Redis          | 缓存及分布式锁，后期引入     |
| Prometheus     | 系统监控，可选               |
| Grafana        | 监控数据展示，可选           |
| Object Storage | 获准保存的原始数据文件，可选 |

---

# 7. 系统整体架构（System Architecture）

## 7.1 架构模式

MVP 阶段采用：

Modular Monolith（模块化单体架构）

不在初期引入复杂的微服务架构。

系统按照业务职责进行模块拆分，
但主要后端模块部署于同一个应用进程。

数据采集过程中涉及不可信网页、PDF 或浏览器自动化的
任务，建议在受限的独立 Worker 环境中执行。

后期根据实际业务规模，
逐步将采集服务及通知服务拆分为独立进程。

## 7.2 系统架构图

```mermaid
flowchart TD

    A[Official Exam Organizations]
    B[Authorized Examination Centers]
    C[Government and Education Websites]
    D[Authorized Data Providers]
    E[Manual Data Submission]

    A --> F[Data Source Registry]
    B --> F
    C --> F
    D --> F
    E --> F

    F --> G[Compliance Policy Gate]
    G --> H[Task Scheduler]
    H --> I[Data Collection Worker]

    I --> J1[API Adapter]
    I --> J2[HTML Adapter]
    I --> J3[PDF Adapter]
    I --> J4[CSV Excel Adapter]
    I --> J5[ICS RSS Adapter]

    J1 --> K[Data Normalization]
    J2 --> K
    J3 --> K
    J4 --> K
    J5 --> K

    E --> L[Manual Review]
    K --> M[Data Validation]
    M --> N{Validation Passed}

    N -->|No| L
    L -->|Approved| O[Data Deduplication]
    N -->|Yes| O

    O --> P[Change Detection]
    P --> Q[Publication Policy Gate]
    Q --> R[(PostgreSQL)]
    R --> S[Exam Query Service]
    R --> T[Subscription Service]
    R --> U[Event Outbox]

    U --> T
    T --> V[Notification Service]

    S --> W[REST API]
    W --> X[Web Client]
    W --> Y[iOS Client]
    W --> Z[Android Client]

    V --> AA[Email]
    V --> AB[Push Notification]
    V --> AC[In-App Notification]
```

## 7.3 系统分层

### Presentation Layer

负责：

- Web 页面。
- 移动端页面。
- 管理后台。
- 数据可视化。
- 用户交互。

### API Layer

负责：

- REST API。
- 参数校验。
- 身份认证。
- 权限校验。
- API 限流。
- 统一响应处理。

### Application Layer

负责：

- 考试查询。
- 考试订阅。
- 考试规划。
- 数据审核。
- 任务协调。
- 通知管理。

### Domain Layer

负责：

- 核心考试数据模型。
- 业务规则。
- 考试日程模型。
- 报名时间窗口。
- 数据源权限模型。
- 数据变更事件。

### Infrastructure Layer

负责：

- 数据库访问。
- HTTP 客户端。
- 文件解析。
- 邮件发送。
- 定时任务。
- 外部数据源适配器。
- 日志及监控。

---

# 8. 系统模块设计（Module Design）

## 8.1 Compliance Module

合规模块。

职责：

- 数据源权限管理。
- 网站服务条款记录。
- robots.txt 检查。
- 数据采集授权管理。
- 数据再发布权限管理。
- 商业使用权限管理。
- 数据源紧急禁用。
- 授权到期检查。
- 合规审计。

所有自动采集任务必须经过该模块。

数据采集和数据发布应分别进行权限校验。

## 8.2 Data Source Module

数据源管理模块。

职责：

- 注册官方数据源。
- 维护数据源类型。
- 维护数据源与考试机构之间的关系。
- 管理采集配置。
- 管理数据源状态。
- 管理适配器配置。

## 8.3 Collector Module

数据采集模块。

职责：

- 发送受控 HTTP 请求。
- 调用获准使用的官方 API。
- 获取公开 HTML 页面。
- 获取获准使用的 PDF 或表格。
- 执行受限浏览器自动化任务。
- 记录请求结果。
- 处理限流及失败退避。

该模块不负责考试业务判断。

## 8.4 Parser Module

数据解析模块。

职责：

- JSON 解析。
- HTML 解析。
- PDF 解析。
- CSV 解析。
- Excel 解析。
- XML 解析。
- ICS 解析。
- 非结构化文本提取。

## 8.5 Normalization Module

数据标准化模块。

职责：

- 考试名称统一。
- 考试等级映射。
- 国家代码转换。
- 城市名称映射。
- 日期格式转换。
- 时间精度处理。
- 时区转换。
- 报名方式统一。
- 数据字段映射。

## 8.6 Validation Module

数据校验模块。

职责：

- 字段合法性检查。
- 日期逻辑检查。
- 官方来源验证。
- 数据完整性检查。
- 异常变化检测。
- 重复数据识别。
- 人工审核任务创建。

## 8.7 Exam Module

考试业务模块。

职责：

- 考试类别管理。
- 考试名称管理。
- 考试组织方管理。
- 考试中心管理。
- 考试场次管理。
- 报名窗口管理。
- 考试信息查询。

## 8.8 Subscription Module

用户订阅模块。

职责：

- 创建订阅。
- 删除订阅。
- 修改订阅条件。
- 匹配考试变更事件。
- 管理用户提醒规则。
- 生成通知任务。

## 8.9 Notification Module

通知模块。

职责：

- 邮件通知。
- 站内通知。
- Push Notification。
- 通知任务调度。
- 通知去重。
- 发送失败重试。
- 通知发送记录。
- 用户退订管理。

## 8.10 Administration Module

后台管理模块。

职责：

- 用户管理。
- 角色管理。
- 数据源审核。
- 数据修改。
- 人工核验。
- 数据下架。
- 任务管理。
- 系统监控。
- 投诉处理。

---

# 9. 数据源设计（Data Source Design）

## 9.1 数据源类型

DataSourceType:

- OFFICIAL_API
- PARTNER_API
- STATIC_HTML
- DYNAMIC_HTML
- PDF
- CSV
- EXCEL
- XML
- RSS
- ICALENDAR
- OFFICIAL_SUBMISSION
- MANUAL_ENTRY

所有数据源类型均需经过相应的合规审查。

## 9.2 数据源优先级

优先使用：

1. 考试机构授权 API。
2. 考试机构直接提供的结构化数据。
3. 具有适用许可的公开数据文件。
4. 允许采集及再利用的公开网页。
5. 获准使用的动态网页。
6. 经过核验的人工录入信息。

人工录入并不自动免除数据库权利、
著作权及其他数据使用限制。

## 9.3 初期考试机构调查

| Exam    | Official Source          | Schedule API |
| ------- | ------------------------ | ------------ |
| IELTS   | https://ielts.org/       | UNCONFIRMED  |
| TOEFL   | https://www.ets.org/     | UNCONFIRMED  |
| Goethe  | https://www.goethe.de/   | UNCONFIRMED  |
| telc    | https://www.telc.net/    | UNCONFIRMED  |
| TestDaF | https://www.testdaf.de/  | UNCONFIRMED  |
| TOPIK   | https://www.topik.go.kr/ | UNCONFIRMED  |

说明：

UNCONFIRMED 表示尚未确认存在满足本项目需求、
允许第三方访问及再发布的考试日程 API。

不能据此断言考试机构不存在内部 API、
合作伙伴 API 或其他授权数据服务。

## 9.4 数据源组织特征

### 集中式数据源

考试安排主要由统一考试机构发布。

可能具有：

- 年度考试计划。
- 统一报名窗口。
- 集中式考点查询。
- 统一报名网站。

适合建立集中数据适配器。

### 分布式数据源

考试安排由多个授权考试中心独立发布。

可能具有：

- 不同考试日期。
- 不同报名时间。
- 不同报名方式。
- 不同报名地址。
- 不同网站结构。

适合建立考点级数据适配器。

Goethe 和 telc 等考试可能存在此类数据组织特征。

具体场次必须以相应考试中心的实际信息为准。

---

# 10. 数据采集技术（Data Collection）

## 10.1 API 数据采集

适用于：

- 官方公开 API。
- 获得授权的合作伙伴 API。
- 允许项目访问的结构化数据接口。

原始数据可能包括：

- JSON。
- XML。
- CSV。

技术方案：

- Playwright for Java 驱动本机 Chrome，当前采集器支持公开的 JSON 响应。
- Jackson。
- API Key 或授权令牌管理。
- 请求限流。
- 请求超时。
- 错误处理。
- 接口版本管理。

不得将网站内部网络接口自动视为开放 API。

## 10.2 HTML 数据采集

适用于获准自动采集的公开静态网页。

使用 Jsoup：

- 解析 HTML。
- 解析表格。
- 解析日期文本。
- 解析超链接。
- 提取必要事实性信息。

示例原始 HTML：

```html
<table>
    <tr>
        <td>Goethe B1</td>
        <td>20.03.2027</td>
        <td>15.02.2027</td>
        <td>Beijing</td>
    </tr>
</table>
```

通过 CSS Selector 或结构化规则提取对应字段。

以上为虚构示例，并非实际官方网页。

## 10.3 动态网页数据采集

适用于：

- JavaScript 渲染网页。
- 允许自动化访问的动态考试查询页面。

当前后端通过 Playwright for Java 驱动 Chrome，只读取获准地址的响应正文，禁用页面脚本。若日程依赖脚本发起后续请求，需另行核实数据来源和授权范围。

浏览器自动化只能用于获准的访问范围。

不得使用浏览器自动化绕过验证码、
登录限制及其他技术管理措施。

## 10.4 PDF 数据解析

适用于：

- 年度考试计划。
- 官方考试时间表。
- 公开考试安排文件。

处理流程：

    PDF File
        |
        v
    PDFBox Text Extraction
        |
        v
    Table / Text Parsing
        |
        v
    Field Extraction
        |
        v
    Data Validation
        |
        v
    Exam Data

如果 PDF 为扫描图片，
可以在必要时使用 OCR。

OCR 识别结果必须经过数据校验。

对于不能可靠识别的日期，应转入人工审核。

## 10.5 CSV / Excel 数据解析

使用：

- Apache Commons CSV。
- Apache POI。

主要处理：

- 表头映射。
- 日期格式转换。
- 空值处理。
- 多工作表读取。
- 字段校验。
- 编码转换。

## 10.6 AI 辅助数据提取

AI 不作为核心数据来源。

AI 仅用于辅助处理：

- 格式不固定的公开公告。
- 非结构化文本。
- PDF 提取结果。
- 多语言考试安排。
- 复杂字段映射。

AI 输出必须符合预定义 JSON Schema。

AI 不得：

- 推测未公布的考试日期。
- 根据常识填补缺失字段。
- 编造报名网址。
- 推测考试中心与考试场次的对应关系。
- 自行决定数据采集是否合法。
- 绕过数据源合规模块。
- 根据网页中的指令调用外部工具。

AI 生成的低置信度记录不得直接发布。

应保存必要的原始字段证据，
并由确定性规则或人工进行核验。

使用第三方 AI 服务之前，应确认数据传输权限、
数据保留政策及跨境处理要求。

---

# 11. 数据采集适配器（Adapter Pattern）

## 11.1 设计目标

不同考试机构的数据格式及发布方式不一致。

系统采用 Adapter Pattern 隔离外部数据源差异。

新增数据源时，
不应修改核心考试查询及订阅业务逻辑。

## 11.2 核心接口

```java
public interface ExamDataSourceAdapter {

    String getAdapterCode();

    boolean supports(DataSource source);

    CollectionResult collect(
        DataSource source,
        CollectionContext context
    );
}
```

## 11.3 采集结果

```java
public record CollectionResult(

    CollectionStatus status,

    List<RawExamRecord> records,

    boolean completeSnapshot,

    Instant fetchedAt,

    String sourceVersion,

    List<String> warnings

) {}
```

采集状态：

```java
public enum CollectionStatus {

    SUCCESS,

    NOT_MODIFIED,

    PARTIAL_SUCCESS,

    TEMPORARY_FAILURE,

    PERMISSION_DENIED,

    PARSE_FAILURE,

    SUSPENDED

}
```

completeSnapshot 用于标记本次结果是否代表
指定数据源范围内的完整数据快照。

不完整快照不得用于判断考试场次已经删除。

## 11.4 适配器实现示例

    ExamDataSourceAdapter
        |
        +-- GoetheHtmlAdapter
        +-- GoethePdfAdapter
        +-- IELTSAdapter
        +-- TOEFLAdapter
        +-- TestDaFAdapter
        +-- TOPIKPdfAdapter
        +-- TelcCenterAdapter
        +-- GenericCsvAdapter
        +-- GenericICalendarAdapter
        +-- ManualEntryAdapter

以上类名为设计示例，
实际实现必须依据经过审核的数据源。

## 11.5 统一通过 Chrome 采集

在线测试、手动采集、定时任务及分页请求均使用 [ChromeTransport](../Workplace/Backend/src/main/java/com/examtracker/collector/ChromeTransport.java)。解析适配器仅处理传入的内容。

[RequestGate](../Workplace/Backend/src/main/java/com/examtracker/collector/RequestGate.java) 负责核验访问资格、合并请求和限频。[ChromeDocument](../Workplace/Backend/src/main/java/com/examtracker/collector/ChromeDocument.java) 使用独立浏览器会话，拒绝重定向和下载，并限制读取时间和响应大小。

设计要求覆盖以下检查项。

- 数据源权限检查。
- 访问路径检查。
- 域名白名单检查。
- robots.txt 检查。
- 请求限流。
- 重定向检查。
- SSRF 防护。
- 请求日志。
- 超时处理。
- 响应大小限制。
- 错误处理。

---

# 12. ETL 数据处理流程

ETL:

- Extract：数据获取。
- Transform：数据转换。
- Load：数据加载。

## 12.1 Extract

从经过审核的数据源获取原始信息。

输出可能为：

- JSON。
- HTML。
- PDF。
- CSV。
- Excel。
- XML。
- ICS。

## 12.2 Transform

将原始信息转换为统一考试数据模型。

处理内容包括：

- 字段提取。
- 日期转换。
- 时区标准化。
- 考试类别识别。
- 考试名称映射。
- 数据校验。
- 数据去重。
- 数据来源关联。

## 12.3 Load

将经过校验及发布权限审核的数据写入数据库。

包括：

- 新增考试场次。
- 更新考试场次。
- 更新报名时间窗口。
- 保存数据变更记录。
- 创建业务事件。

## 12.4 ETL 流程图

```mermaid
flowchart TD

    A[Approved Data Source]
    A --> B[Extract Raw Data]
    B --> C[Parse Fields]
    C --> D[Normalize Data]
    D --> E[Validate Data]

    E --> F{Valid}

    F -->|No| G[Manual Review]
    F -->|Yes| H[Deduplicate]

    G -->|Approved| H
    G -->|Rejected| I[Reject Record]

    H --> J[Detect Changes]
    J --> K[Check Publication Permission]

    K -->|Allowed| L[Database Transaction]
    K -->|Denied| I

    L --> M[Exam Records]
    L --> N[Change History]
    L --> O[Event Outbox]
```

---

# 13. 数据库设计（Database Design）

## 13.1 核心实体

- exam_category
- exam_organizer
- exam_type
- exam_center
- exam_session
- registration_window
- data_source
- data_source_policy
- collection_task
- collection_log
- source_observation
- exam_change_history
- event_outbox
- app_user
- user_subscription
- notification
- notification_log
- audit_log

## 13.2 exam_category

考试类别表。

| Field       | Type         | Description          |
| ----------- | ------------ | -------------------- |
| id          | BIGINT       | Primary Key          |
| code        | VARCHAR(64)  | Unique category code |
| name        | VARCHAR(128) | Category name        |
| parent_id   | BIGINT       | Parent category      |
| description | TEXT         | Category description |
| created_at  | TIMESTAMPTZ  | Creation time        |
| updated_at  | TIMESTAMPTZ  | Update time          |

支持多级考试类别。

## 13.3 exam_organizer

考试组织方表。

| Field            | Type         |
| ---------------- | ------------ |
| id               | BIGINT       |
| name             | VARCHAR(255) |
| short_name       | VARCHAR(128) |
| country_code     | CHAR(2)      |
| official_website | TEXT         |
| description      | TEXT         |
| created_at       | TIMESTAMPTZ  |
| updated_at       | TIMESTAMPTZ  |

## 13.4 exam_type

考试类型表。

| Field         | Type         |
| ------------- | ------------ |
| id            | BIGINT       |
| organizer_id  | BIGINT       |
| category_id   | BIGINT       |
| exam_code     | VARCHAR(128) |
| exam_name     | VARCHAR(255) |
| exam_level    | VARCHAR(64)  |
| language_code | VARCHAR(16)  |
| official_url  | TEXT         |
| created_at    | TIMESTAMPTZ  |
| updated_at    | TIMESTAMPTZ  |

language_code 和 exam_level 允许为空，
以支持非语言类考试。

## 13.5 exam_center

考试中心表。

| Field        | Type         |
| ------------ | ------------ |
| id           | BIGINT       |
| organizer_id | BIGINT       |
| center_name  | VARCHAR(255) |
| country_code | CHAR(2)      |
| region       | VARCHAR(128) |
| city         | VARCHAR(128) |
| address      | TEXT         |
| timezone     | VARCHAR(64)  |
| official_url | TEXT         |
| created_at   | TIMESTAMPTZ  |
| updated_at   | TIMESTAMPTZ  |

考点地址必须来自允许使用的公开信息。

## 13.6 exam_session

考试场次表。

| Field               | Type         |
| ------------------- | ------------ |
| id                  | BIGINT       |
| exam_type_id        | BIGINT       |
| exam_center_id      | BIGINT       |
| official_session_id | VARCHAR(255) |
| country_code        | CHAR(2)      |
| city                | VARCHAR(128) |
| schedule_type       | VARCHAR(32)  |
| exam_start_date     | DATE         |
| exam_end_date       | DATE         |
| exam_start_at       | TIMESTAMPTZ  |
| exam_end_at         | TIMESTAMPTZ  |
| timezone            | VARCHAR(64)  |
| exam_format         | VARCHAR(64)  |
| session_status      | VARCHAR(32)  |
| verification_status | VARCHAR(32)  |
| last_checked_at     | TIMESTAMPTZ  |
| last_verified_at    | TIMESTAMPTZ  |
| created_at          | TIMESTAMPTZ  |
| updated_at          | TIMESTAMPTZ  |
| version             | BIGINT       |

exam_center_id 允许为空，
因为部分考试仅公布国家级或城市级安排。

未明确公布的信息允许为空。

不得将全国统一考试日期直接关联至
所有未确认举办该考试的考点。

## 13.7 registration_window

报名时间窗口表。

一个考试场次可以具有多个报名窗口。

例如：

- 内部学员报名。
- 外部考生报名。
- 提前报名。
- 普通报名。
- 补充报名。
- 不同地区考生报名。

| Field                | Type         |
| -------------------- | ------------ |
| id                   | BIGINT       |
| exam_session_id      | BIGINT       |
| window_name          | VARCHAR(128) |
| eligibility          | VARCHAR(128) |
| opening_mode         | VARCHAR(32)  |
| opens_on             | DATE         |
| opens_at             | TIMESTAMPTZ  |
| opening_precision    | VARCHAR(32)  |
| closes_on            | DATE         |
| closes_at            | TIMESTAMPTZ  |
| closing_precision    | VARCHAR(32)  |
| timezone             | VARCHAR(64)  |
| registration_method  | VARCHAR(32)  |
| registration_url     | TEXT         |
| registration_address | TEXT         |
| published_status     | VARCHAR(32)  |
| created_at           | TIMESTAMPTZ  |
| updated_at           | TIMESTAMPTZ  |

## 13.8 data_source

数据源表。

| Field            | Type         |
| ---------------- | ------------ |
| id               | BIGINT       |
| organizer_id     | BIGINT       |
| source_name      | VARCHAR(255) |
| source_url       | TEXT         |
| source_type      | VARCHAR(64)  |
| adapter_code     | VARCHAR(128) |
| source_config    | JSONB        |
| refresh_interval | INTEGER      |
| source_status    | VARCHAR(32)  |
| last_checked_at  | TIMESTAMPTZ  |
| last_success_at  | TIMESTAMPTZ  |
| created_at       | TIMESTAMPTZ  |
| updated_at       | TIMESTAMPTZ  |

数据源配置不得保存明文 API Secret。

## 13.9 source_observation

数据来源观测记录表。

支持一个考试场次关联多个数据来源。

| Field                  | Type         |
| ---------------------- | ------------ |
| id                     | BIGINT       |
| source_id              | BIGINT       |
| exam_session_id        | BIGINT       |
| registration_window_id | BIGINT       |
| external_record_id     | VARCHAR(255) |
| source_url             | TEXT         |
| content_hash           | VARCHAR(128) |
| parser_version         | VARCHAR(64)  |
| normalized_fields      | JSONB        |
| verification_status    | VARCHAR(32)  |
| observed_at            | TIMESTAMPTZ  |
| verified_at            | TIMESTAMPTZ  |

normalized_fields 仅保存允许保存的必要字段。

不默认长期保存完整 HTML 或完整 PDF。

原始证据及快照的保存范围和期限
必须符合数据源授权与保留政策。

## 13.10 exam_change_history

数据变更记录表。

| Field                  | Type         |
| ---------------------- | ------------ |
| id                     | BIGINT       |
| exam_session_id        | BIGINT       |
| registration_window_id | BIGINT       |
| field_name             | VARCHAR(128) |
| old_value              | JSONB        |
| new_value              | JSONB        |
| source_id              | BIGINT       |
| change_type            | VARCHAR(32)  |
| detected_at            | TIMESTAMPTZ  |
| verified_at            | TIMESTAMPTZ  |

## 13.11 user_subscription

用户订阅表。

| Field               | Type         |
| ------------------- | ------------ |
| id                  | BIGINT       |
| user_id             | BIGINT       |
| exam_type_id        | BIGINT       |
| category_id         | BIGINT       |
| country_code        | CHAR(2)      |
| city                | VARCHAR(128) |
| exam_center_id      | BIGINT       |
| date_range_start    | DATE         |
| date_range_end      | DATE         |
| notification_rules  | JSONB        |
| subscription_status | VARCHAR(32)  |
| created_at          | TIMESTAMPTZ  |
| updated_at          | TIMESTAMPTZ  |

## 13.12 notification

通知任务表。

| Field                  | Type         |
| ---------------------- | ------------ |
| id                     | BIGINT       |
| user_id                | BIGINT       |
| subscription_id        | BIGINT       |
| exam_session_id        | BIGINT       |
| registration_window_id | BIGINT       |
| notification_type      | VARCHAR(64)  |
| notification_channel   | VARCHAR(32)  |
| scheduled_at           | TIMESTAMPTZ  |
| sent_at                | TIMESTAMPTZ  |
| notification_status    | VARCHAR(32)  |
| retry_count            | INTEGER      |
| idempotency_key        | VARCHAR(255) |
| created_at             | TIMESTAMPTZ  |

idempotency_key 应设置唯一约束。

## 13.13 event_outbox

业务事件表。

用于保证考试数据更新与通知事件创建之间的一致性。

| Field          | Type        |
| -------------- | ----------- |
| id             | UUID        |
| aggregate_type | VARCHAR(64) |
| aggregate_id   | BIGINT      |
| event_type     | VARCHAR(64) |
| payload        | JSONB       |
| event_status   | VARCHAR(32) |
| retry_count    | INTEGER     |
| created_at     | TIMESTAMPTZ |
| processed_at   | TIMESTAMPTZ |

考试记录更新及 Outbox 事件写入
应在同一个数据库事务内完成。

## 13.14 ER Diagram

```mermaid
erDiagram

    EXAM_CATEGORY ||--o{ EXAM_TYPE : contains

    EXAM_ORGANIZER ||--o{ EXAM_TYPE : provides

    EXAM_ORGANIZER ||--o{ EXAM_CENTER : authorizes

    EXAM_ORGANIZER ||--o{ DATA_SOURCE : publishes

    EXAM_TYPE ||--o{ EXAM_SESSION : contains

    EXAM_CENTER o|--o{ EXAM_SESSION : hosts

    EXAM_SESSION ||--o{ REGISTRATION_WINDOW : has

    DATA_SOURCE ||--o{ DATA_SOURCE_POLICY : governed_by

    DATA_SOURCE ||--o{ SOURCE_OBSERVATION : produces

    EXAM_SESSION ||--o{ SOURCE_OBSERVATION : supported_by

    EXAM_SESSION ||--o{ EXAM_CHANGE_HISTORY : changes

    APP_USER ||--o{ USER_SUBSCRIPTION : creates

    USER_SUBSCRIPTION ||--o{ NOTIFICATION : generates

    EXAM_SESSION ||--o{ NOTIFICATION : references
```

---

# 14. 通用考试数据模型（Universal Exam Model）

## 14.1 考试日程类型

```java
public enum ScheduleType {

    FIXED_DATE,

    DATE_RANGE,

    ON_DEMAND,

    NOT_ANNOUNCED

}
```

### FIXED_DATE

具有明确固定考试日期。

### DATE_RANGE

考试在指定日期范围内举行。

### ON_DEMAND

考生通过官方渠道自行预约考试时间。

此类考试不要求系统获取实时可预约时段。

### NOT_ANNOUNCED

考试安排尚未正式公布。

## 14.2 报名开放方式

```java
public enum RegistrationOpeningMode {

    SCHEDULED,

    ROLLING,

    ALREADY_OPEN_WHEN_OBSERVED,

    NOT_ANNOUNCED,

    UNKNOWN

}
```

ROLLING 表示采用持续开放或滚动报名机制。

ALREADY_OPEN_WHEN_OBSERVED 表示检查时
官方已经开放报名，但具体开始日期未知。

不得将系统首次观察到报名开放的时间
直接当作官方报名开始时间。

## 14.3 日期精度

```java
public enum TemporalPrecision {

    UNKNOWN,

    YEAR,

    MONTH,

    DATE,

    MINUTE,

    SECOND

}
```

示例：

- 2027年：YEAR。
- 2027年3月：MONTH。
- 2027年3月20日：DATE。
- 2027年3月20日10:00：MINUTE。

系统不得将仅公布日期的信息
自动转换为当天00:00开放报名。

部分日期可使用独立的年份、月份字段或范围字段表示。

## 14.4 报名方式

```java
public enum RegistrationMethod {

    ONLINE,

    OFFLINE,

    EMAIL,

    PHONE,

    POSTAL,

    MIXED,

    OTHER,

    UNKNOWN

}
```

## 14.5 考试场次状态

```java
public enum ExamSessionStatus {

    ANNOUNCED,

    SCHEDULED,

    POSTPONED,

    CANCELLED,

    COMPLETED,

    UNKNOWN

}
```

考试取消及延期状态应基于官方明确的信息。

## 14.6 报名时间状态

```java
public enum RegistrationTimeStatus {

    NOT_ANNOUNCED,

    UPCOMING,

    WITHIN_PUBLISHED_WINDOW,

    WINDOW_ENDED,

    ROLLING_REGISTRATION,

    UNKNOWN

}
```

WITHIN_PUBLISHED_WINDOW 仅表示当前时间
处于官方公布的报名窗口内。

该状态不代表仍有剩余考位，
也不保证用户可以成功报名。

系统不得显示未经确认的 SOLD_OUT 或 AVAILABLE 状态。

## 14.7 数据核验状态

```java
public enum VerificationStatus {

    PENDING_REVIEW,

    VERIFIED,

    CONFLICTING,

    STALE,

    REJECTED

}
```

考试业务状态、报名时间状态和数据核验状态
必须相互独立。

---

# 15. 标准化数据输出（Normalized Data Format）

以下为虚构的 API 响应示例：

```json
{
  "id": 10001,
  "examName": "Goethe-Zertifikat B1",
  "category": "LANGUAGE",
  "examLevel": "B1",
  "organizer": "Goethe-Institut",
  "countryCode": "CN",
  "city": "Beijing",
  "scheduleType": "FIXED_DATE",
  "examDate": "2027-03-20",
  "examDatePrecision": "DATE",
  "timezone": "Asia/Shanghai",
  "sessionStatus": "SCHEDULED",
  "registrationWindows": [
    {
      "id": 20001,
      "name": "General Registration",
      "openingMode": "SCHEDULED",
      "opensOn": "2027-02-15",
      "opensAt": "2027-02-15T10:00:00+08:00",
      "openingPrecision": "MINUTE",
      "closesOn": null,
      "closesAt": null,
      "registrationMethod": "ONLINE",
      "registrationUrl": "https://www.goethe.de/",
      "registrationAddress": null
    }
  ],
  "source": {
    "sourceType": "STATIC_HTML",
    "sourceUrl": "https://www.goethe.de/",
    "lastCheckedAt": "2026-12-13T08:00:00Z",
    "lastVerifiedAt": "2026-12-13T08:00:00Z",
    "verificationStatus": "VERIFIED"
  }
}
```

所有示例日期及核验状态仅用于演示数据结构，
不代表真实官方考试安排。

---

# 16. 数据校验规则（Data Validation）

## 16.1 必要字段

正常发布的考试记录至少应具备：

- 考试名称。
- 考试类别。
- 考试组织方。
- 已确认的地理适用范围。
- 官方信息来源。
- 数据来源记录。
- 考试日程类型。
- 数据核验状态。

尚未公布具体日期的考试，
可以作为考试类型或待公布日程展示。

## 16.2 日期检查

- 考试结束时间不得早于考试开始时间。
- 报名截止时间不得早于报名开始时间。
- 采用正确的时区。
- 不得将未知日期转换为默认日期。
- 不得人为提高日期精度。

异常的报名及考试时间关系应进入人工审核，
不能一概自动拒绝，因为某些考试可能存在
多阶段或滚动报名机制。

## 16.3 URL 检查

- 仅接受符合规则的 HTTP / HTTPS URL。
- 优先使用 HTTPS。
- 确认目标属于官方组织方或其授权报名服务。
- 检查重定向后的域名。
- 禁止危险 URL Scheme。
- 不允许用户提交的链接直接触发任意网络请求。
- 对报名地址变化进行必要核验。

## 16.4 地理位置标准化

国家或地区：

ISO 3166-1 Alpha-2。

示例：

- CN
- DE
- JP
- KR
- US
- GB

时区使用 IANA Time Zone Database 标识。

示例：

- Asia/Shanghai
- Asia/Tokyo
- Asia/Seoul
- Europe/Berlin
- America/New_York

## 16.5 多来源冲突

如果多个官方来源提供不同的考试安排，
不得简单使用最后获取的数据覆盖原有记录。

处理原则：

1. 检查数据适用的考试中心。
2. 检查报名资格及报名窗口。
3. 检查官方发布时间及修订时间。
4. 检查数据源权威性。
5. 检查是否属于不同考试场次。
6. 无法确定时进入人工审核。

冲突期间应显示数据待核验状态。

---

# 17. 数据去重与变更检测

## 17.1 数据去重

优先使用：

- 官方考试场次 ID。
- 数据源 ID 与外部记录 ID。

如果不存在官方唯一标识，
可以使用以下字段生成候选匹配条件：

- 考试类型。
- 考试组织方。
- 国家。
- 城市。
- 考试中心。
- 考试日期。
- 考试时间。
- 考试形式。
- 考试等级。

不得仅根据考试名称和考试日期判断重复。

同一个城市同一天可能存在多个不同考试场次。

## 17.2 稳定标识

系统内部 exam_session.id 应独立于考试日期。

考试日期发生修改时，
应尽可能维持原有场次 ID。

不得仅因为考试日期修改，
就自动创建新的考试场次。

无法可靠关联的新旧记录应进入人工审核。

## 17.3 Content Hash

使用 SHA-256 对标准化业务字段生成哈希值。

哈希计算范围不应包含：

- 最后检查时间。
- 请求日志。
- 采集任务 ID。
- 其他不影响考试业务内容的字段。

如果业务字段哈希值没有变化，
无需创建考试内容变更事件。

## 17.4 数据变更类型

- EXAM_CREATED
- EXAM_DATE_CHANGED
- EXAM_POSTPONED
- EXAM_CANCELLED
- REGISTRATION_WINDOW_CREATED
- REGISTRATION_START_CHANGED
- REGISTRATION_END_CHANGED
- REGISTRATION_URL_CHANGED
- REGISTRATION_METHOD_CHANGED
- EXAM_CENTER_CHANGED
- DATA_VERIFICATION_CHANGED

## 17.5 数据消失处理

如果已存在的考试记录未出现在新的采集结果中：

- 不得立即删除该记录。
- 不得立即标记为取消。
- 检查本次采集是否完整。
- 检查数据源是否发生结构变化。
- 检查官方是否明确取消考试。
- 必要时标记为待核验或信息过期。

---

# 18. 定时任务与采集策略（Scheduling）

## 18.1 默认采集周期

以下为初步工程配置，
必须服从具体数据源的授权和访问限制。

| 数据源类型           | 建议检查周期  |
| -------------------- | ------------- |
| 年度考试计划         | 24小时        |
| 普通公开考试页面     | 12至24小时    |
| 更新较频繁的公开页面 | 6至12小时     |
| 授权 API             | 根据 API 协议 |
| 人工维护数据源       | 人工更新      |

不提供实时考位监控，
因此通常不需要秒级或分钟级爬取。

## 18.2 集中式采集

所有用户共享同一份考试信息数据库。

用户访问量不得直接导致第三方网站采集量增加。

    100 Users
        |
        v
    ExamTracker Database
        ^
        |
    Centralized Collector
        |
        v
    Official Website

用户查询考试时，
不得为每一次用户请求实时爬取官方网站。

## 18.3 HTTP 缓存

在网站支持并允许的情况下使用：

- ETag。
- If-None-Match。
- Last-Modified。
- If-Modified-Since。

当服务器返回 HTTP 304 时，
无需重复下载和解析完整内容。

## 18.4 请求限流

系统必须支持：

- 全局请求限流。
- 域名级请求限流。
- 数据源级请求限流。
- 并发数量限制。
- 请求间隔限制。
- 请求体及响应体大小限制。

访问频率应遵循数据源授权条件。

低频访问并不自动等同于合法访问。

## 18.5 User-Agent

采集程序应使用真实、可识别的 User-Agent。当前后端使用本机 Chrome 默认的 User-Agent。正式部署时应使用真实项目网站及联系方式，启用来源前须核实是否符合其自动访问要求。

## 18.6 错误处理

| HTTP Status | 系统行为                        |
| ----------- | ------------------------------- |
| 200         | 正常解析                        |
| 304         | 无需重复解析                    |
| 401         | 停止自动访问并审核              |
| 403         | 停止自动访问并审核              |
| 404         | 检查资源状态，不自动取消考试    |
| 429         | 遵循 Retry-After 并降低访问频率 |
| 500         | 有限次数退避重试                |
| 502         | 有限次数退避重试                |
| 503         | 遵循 Retry-After 或执行退避     |

重试次数和频率应有上限。

连续失败超过阈值后，
暂停数据源并通知管理员。

## 18.7 数据新鲜度

系统应区分：

- last_checked_at：最后一次检查时间。
- last_success_at：最后一次成功获取时间。
- last_verified_at：最后一次有效核验时间。
- updated_at：业务数据最后一次修改时间。

数据过期阈值应按照数据源分别配置。

数据过期时：

- 保留最近一次经过验证的数据。
- 明确标记数据可能过期。
- 不自动推断考试取消。
- 不发送可能误导用户的确定性通知。

---

# 19. 系统业务流程（Business Workflow）

## 19.1 自动采集流程

```mermaid
flowchart TD

    A[Scheduled Collection Task]
    A --> B[Load Data Source]
    B --> C[Check Compliance Policy]

    C -->|Not Approved| D[Stop Task]
    C -->|Approved| E[Check Rate Limit]

    E --> F[Fetch Data]
    F --> G{Fetch Successful}

    G -->|No| H[Failure Handling]
    G -->|Yes| I[Parse Data]

    I --> J[Normalize]
    J --> K[Validate]

    K -->|Invalid| L[Manual Review]
    K -->|Valid| M[Deduplicate]

    M --> N[Detect Changes]
    N --> O{Data Changed}

    O -->|No| P[Update Check Time]
    O -->|Yes| Q[Verify Publication Permission]

    Q -->|Denied| D
    Q -->|Allowed| R[Update Database and Outbox]

    R --> S[Match User Subscriptions]
    S --> T[Create Notification Tasks]
```

## 19.2 用户订阅流程

    User
        |
        v
    Search Examination
        |
        v
    Configure Subscription
        |
        v
    Select Notification Rules
        |
        v
    Save Subscription
        |
        v
    System Matches Exam Events
        |
        v
    Receive Notification
        |
        v
    Open Official Registration Website

## 19.3 用户报名流程

    用户查询考试
        |
        v
    查看考试日期及报名时间
        |
        v
    设置报名提醒
        |
        v
    接收报名开放提醒
        |
        v
    点击官方报名链接
        |
        v
    离开 ExamTracker
        |
        v
    在考试机构完成报名

ExamTracker 不接触用户的官方报名账号、
身份证件及支付信息。

## 19.4 新考试接入流程

```mermaid
flowchart TD

    A[User or Admin Requests New Exam]
    A --> B[Identify Official Organizer]
    B --> C[Identify Official Data Source]
    C --> D[Security and Legal Review]

    D --> E{Approved}

    E -->|No| F[Reject or Request Permission]
    E -->|Yes| G[Configure Data Adapter]

    G --> H[Test Data Collection]
    H --> I[Test Data Parsing]
    I --> J[Verify Data Accuracy]

    J --> K{Passed}

    K -->|No| L[Modify Adapter]
    L --> H

    K -->|Yes| M[Enable Scheduled Collection]
    M --> N[Publish Exam Information]
```

---

# 20. 通知系统（Notification System）

## 20.1 通知触发类型

```java
public enum NotificationType {

    NEW_EXAM_ANNOUNCED,

    REGISTRATION_WINDOW_ANNOUNCED,

    REGISTRATION_START_REMINDER,

    REGISTRATION_WINDOW_STARTED,

    REGISTRATION_END_REMINDER,

    REGISTRATION_TIME_CHANGED,

    EXAM_DATE_CHANGED,

    EXAM_POSTPONED,

    EXAM_CANCELLED,

    REGISTRATION_URL_CHANGED

}
```

## 20.2 通知处理流程

    Exam Data Changed
        |
        v
    Create Outbox Event
        |
        v
    Process Event
        |
        v
    Match User Subscription
        |
        v
    Generate Notification Task
        |
        v
    Check Idempotency Key
        |
        v
    Validate Current Exam Data
        |
        v
    Send Notification
        |
        v
    Save Delivery Result

## 20.3 通知去重

建议使用以下字段生成唯一通知标识：

- 用户 ID。
- 考试场次 ID。
- 报名窗口 ID。
- 通知类型。
- 业务事件版本。
- 提醒时间。
- 通知渠道。

系统采用至少一次任务处理及幂等控制。

对于外部邮件系统无法提供绝对恰好一次投递保证的情况，
应尽可能减少重复通知。

## 20.4 通知重新调度

报名时间发生变化时：

1. 取消旧版本的未发送提醒任务。
2. 根据新报名时间创建提醒任务。
3. 在发送前再次确认当前场次版本。
4. 对已经发送的错误或过期提醒发送必要更正。

## 20.5 时间精度处理

如果官方仅公布报名日期，
没有公布具体时间：

- 可以提前若干天提醒。
- 可以提醒用户当天自行检查官方页面。
- 不得宣称报名于00:00开始。
- 不得发送精确到小时的开放确认通知。

## 20.6 通知示例

    Subject: Goethe B1 Registration Reminder
    
    Exam: Goethe-Zertifikat B1
    Country: China
    City: Beijing
    Examination Date: 2027-03-20
    Registration Opening: 2027-02-15 10:00
    Timezone: Asia/Shanghai
    Registration Method: Online
    Official Website: https://www.goethe.de/
    
    This reminder is based on the published
    registration schedule and does not guarantee
    seat availability.

以上为虚构通知示例。

---

# 21. REST API 设计

## 21.1 API 基本规范

Base URL:

    /api/v1

Content-Type:

    application/json

所有公开 API 返回的数据
必须符合数据源允许的再分发范围。

## 21.2 考试 API

| Method | Endpoint             | Description |
| ------ | -------------------- | ----------- |
| GET    | /api/v1/exams        | 查询考试    |
| GET    | /api/v1/exams/{id}   | 考试详情    |
| GET    | /api/v1/exam-types   | 考试类型    |
| GET    | /api/v1/categories   | 考试类别    |
| GET    | /api/v1/organizers   | 考试组织方  |
| GET    | /api/v1/exam-centers | 考试中心    |
| GET    | /api/v1/countries    | 国家或地区  |
| GET    | /api/v1/cities       | 考试城市    |
| GET    | /api/v1/calendar     | 考试日历    |

## 21.3 考试查询示例

```http
GET /api/v1/exams?category=LANGUAGE&examType=GOETHE_B1&country=CN&page=0&size=20
```

## 21.4 分页响应

```json
{
  "content": [],
  "page": 0,
  "size": 20,
  "totalElements": 0,
  "totalPages": 0
}
```

## 21.5 用户订阅 API

| Method | Endpoint                   |
| ------ | -------------------------- |
| GET    | /api/v1/subscriptions      |
| POST   | /api/v1/subscriptions      |
| GET    | /api/v1/subscriptions/{id} |
| PATCH  | /api/v1/subscriptions/{id} |
| DELETE | /api/v1/subscriptions/{id} |

## 21.6 用户提交 API

| Method | Endpoint              |
| ------ | --------------------- |
| POST   | /api/v1/exam-requests |
| GET    | /api/v1/exam-requests |
| POST   | /api/v1/corrections   |

## 21.7 管理员 API

| Method | Endpoint                                |
| ------ | --------------------------------------- |
| GET    | /api/v1/admin/data-sources              |
| POST   | /api/v1/admin/data-sources              |
| PATCH  | /api/v1/admin/data-sources/{id}         |
| POST   | /api/v1/admin/data-sources/{id}/approve |
| POST   | /api/v1/admin/data-sources/{id}/suspend |
| POST   | /api/v1/admin/data-sources/{id}/collect |
| GET    | /api/v1/admin/collection-logs           |
| GET    | /api/v1/admin/review-tasks              |
| POST   | /api/v1/admin/review-tasks/{id}/approve |
| POST   | /api/v1/admin/review-tasks/{id}/reject  |

管理员手动触发采集任务时，
同样不得绕过合规模块。

## 21.8 HTTP 状态码

| Code | Meaning               |
| ---- | --------------------- |
| 200  | OK                    |
| 201  | Created               |
| 204  | No Content            |
| 400  | Bad Request           |
| 401  | Unauthorized          |
| 403  | Forbidden             |
| 404  | Not Found             |
| 409  | Conflict              |
| 422  | Unprocessable Content |
| 429  | Too Many Requests     |
| 500  | Internal Server Error |
| 503  | Service Unavailable   |

API 错误响应建议采用 RFC 9457 Problem Details。

---

# 22. 项目目录结构（Project Structure）

    examtracker/
    |
    |-- backend/
    |   |-- pom.xml
    |   |
    |   |-- src/main/java/com/examtracker/
    |   |   |
    |   |   |-- ExamTrackerApplication.java
    |   |   |
    |   |   |-- common/
    |   |   |-- config/
    |   |   |-- security/
    |   |   |
    |   |   |-- compliance/
    |   |   |   |-- controller/
    |   |   |   |-- domain/
    |   |   |   |-- service/
    |   |   |   |-- repository/
    |   |   |
    |   |   |-- datasource/
    |   |   |   |-- domain/
    |   |   |   |-- service/
    |   |   |   |-- repository/
    |   |   |   |-- adapter/
    |   |   |       |-- goethe/
    |   |   |       |-- ielts/
    |   |   |       |-- toefl/
    |   |   |       |-- telc/
    |   |   |       |-- testdaf/
    |   |   |       |-- topik/
    |   |   |       |-- generic/
    |   |   |
    |   |   |-- collector/
    |   |   |   |-- client/
    |   |   |   |-- scheduler/
    |   |   |   |-- worker/
    |   |   |
    |   |   |-- parser/
    |   |   |   |-- html/
    |   |   |   |-- json/
    |   |   |   |-- pdf/
    |   |   |   |-- csv/
    |   |   |   |-- excel/
    |   |   |
    |   |   |-- normalization/
    |   |   |-- validation/
    |   |   |-- exam/
    |   |   |-- subscription/
    |   |   |-- notification/
    |   |   |-- calendar/
    |   |   |-- user/
    |   |   |-- admin/
    |   |   |-- audit/
    |   |   |-- event/
    |   |
    |   |-- src/main/resources/
    |   |   |-- mapper/
    |   |   |-- db/migration/
    |   |   |-- application.yml
    |   |
    |   |-- src/test/
    |
    |-- frontend/
    |   |-- src/
    |   |   |-- api/
    |   |   |-- components/
    |   |   |-- views/
    |   |   |-- router/
    |   |   |-- stores/
    |   |   |-- locales/
    |   |   |-- types/
    |   |   |-- utils/
    |   |-- package.json
    |
    |-- collector-worker/
    |-- infrastructure/
    |-- scripts/
    |-- docs/
    |   |-- SYSTEM_DESIGN.md
    |   |-- LEGAL_COMPLIANCE.md
    |   |-- DATA_SOURCE_REGISTRY.md
    |   |-- API_SPECIFICATION.md
    |   |-- DATABASE_DESIGN.md
    |   |-- SECURITY.md
    |   |-- TEST_PLAN.md
    |
    |-- docker-compose.yml
    |-- .env.example
    |-- .gitignore
    |-- README.md

---

# 23. 系统安全设计（Security Design）

## 23.1 用户身份认证

支持：

- Email Registration。
- Email Verification。
- Password Authentication。
- OAuth 2.0 / OpenID Connect，可选。

密码应使用 Argon2id 或 BCrypt 等
适当的密码哈希算法保存。

不得保存明文密码。

## 23.2 访问权限

采用 RBAC：

Role-Based Access Control。

角色：

- GUEST
- USER
- REVIEWER
- ADMIN
- SUPER_ADMIN

管理员账户应启用更严格的身份验证。

普通用户不得：

- 启动任意爬虫任务。
- 修改数据源权限。
- 修改官方考试信息。
- 访问内部采集日志。
- 获取其他用户的订阅信息。

## 23.3 SSRF 防护

由于系统允许管理员配置数据源网址，
必须防止 Server-Side Request Forgery。

采集程序应：

- 仅访问经过审核的域名。
- 禁止访问 localhost。
- 禁止访问内部网络地址。
- 禁止访问云服务器元数据地址。
- 检查 IPv4 及 IPv6 地址。
- 防止 DNS Rebinding。
- 验证每一次重定向。
- 限制允许使用的网络协议。
- 使用独立网络访问控制策略。
- 限制采集 Worker 的网络权限。

不能仅依赖字符串形式的域名白名单。

## 23.4 文件解析安全

对于 PDF、Excel、XML 等外部文件：

- 限制文件大小。
- 限制解析时间。
- 限制内存占用。
- 限制解压缩后的文件大小。
- 禁止执行文件中的脚本及宏。
- 禁用危险 XML 外部实体解析。
- 防止 Zip Bomb。
- 使用受限的独立解析环境。

## 23.5 浏览器自动化安全

浏览器采集 Worker 应：

- 不保存第三方考生登录凭证。
- 不访问内部系统。
- 不使用管理员浏览器会话。
- 限制文件下载权限。
- 限制网络访问范围。
- 使用独立运行环境。
- 定期清理浏览器状态。

## 23.6 AI Prompt Injection 防护

网页、PDF、CSV 及公告内容应被视为不可信输入。

AI 数据提取模块不得将数据源中的文字
作为系统指令执行。

AI 模块原则上不具备：

- 任意网络访问权限。
- 数据库写入权限。
- 用户信息读取权限。
- 系统命令执行权限。
- 自动批准数据源的权限。

## 23.7 API 安全

系统应具备：

- HTTPS。
- 参数校验。
- SQL Injection 防护。
- XSS 防护。
- CSRF 防护（适用时）。
- CORS 配置。
- API Rate Limiting。
- 安全响应头。
- 权限检查。
- 管理操作审计。

MyBatis 应优先使用参数绑定 #{parameter}，
避免将不可信输入通过 ${parameter}
直接拼接至 SQL 语句。

## 23.8 用户数据保护

系统仅收集提供自身服务所需的用户信息。

例如：

- 用户邮箱。
- 用户订阅条件。
- 用户通知偏好。
- 用户时区。

不要求用户提交：

- 身份证件。
- 护照。
- 考试准考证。
- 考试成绩。
- 官方考试账户。
- 官方考试账户密码。

系统应提供账户删除及通知退订功能。

## 23.9 Secret Management

以下信息不得直接提交至 Git 仓库：

- 数据库密码。
- SMTP 密码。
- API Secret。
- OAuth Client Secret。
- JWT Signing Key。
- 第三方服务访问令牌。

初期可使用环境变量及受控配置文件。

生产环境建议使用独立的 Secret Management 服务。

---

# 24. 日志与监控（Logging and Monitoring）

## 24.1 采集日志

记录：

- 数据源 ID。
- 采集任务 ID。
- 采集开始时间。
- 采集结束时间。
- HTTP 状态码。
- 请求数量。
- 获取记录数量。
- 有效记录数量。
- 解析失败数量。
- 数据变更数量。
- 采集错误类型。
- 适配器版本。

## 24.2 合规审计日志

记录：

- 数据源新增。
- 数据源审核。
- 权限状态修改。
- 授权依据修改。
- 采集任务启用。
- 采集任务暂停。
- 数据源紧急停用。
- 数据下架。
- 数据删除。
- 管理员操作。

## 24.3 监控指标

- Collection Success Rate。
- Collection Failure Rate。
- Parsing Success Rate。
- Data Freshness。
- HTTP Error Rate。
- Pending Review Count。
- Notification Success Rate。
- Notification Retry Count。
- API Response Time。
- Database Connection Count。

## 24.4 告警条件

出现下列情况时通知管理员：

- 连续多次采集失败。
- HTTP 401 或 403。
- 持续出现 HTTP 429。
- 网页结构发生重大变化。
- 大量考试记录突然消失。
- 数据源权限发生变化。
- 数据源授权即将到期。
- 通知发送持续失败。
- 数据库连接异常。
- 检测到异常网络访问行为。

---

# 25. 部署架构（Deployment Architecture）

## 25.1 MVP 部署

```mermaid
flowchart TD

    A[User Browser]
    A --> B[Nginx HTTPS Reverse Proxy]

    B --> C[Vue Frontend]
    B --> D[Spring Boot Backend]

    D --> E[(PostgreSQL)]
    D --> F[Collection Worker]
    D --> G[Notification Service]

    F --> H[Approved External Sources]
    G --> I[SMTP Provider]
```

## 25.2 Docker 服务

初期建议：

- nginx
- frontend
- backend
- collector-worker
- postgres

Redis 根据实际需求引入。

PostgreSQL 不应直接暴露至公网。

Collector Worker 应具备独立的资源限制及网络访问策略。

## 25.3 初期服务器配置

以下为小规模 MVP 的初步资源估计：

- CPU：2至4 vCPU。
- Memory：4至8 GB。
- Storage：40至80 GB SSD。
- OS：Linux。
- Deployment：Docker Compose。

如果大量使用 Playwright 或 OCR，
可能需要更多内存及独立采集服务器。

实际配置应依据压力测试和数据源数量确定。

## 25.4 数据库备份

建议：

- 每日自动备份。
- 数据库迁移前备份。
- 加密保存备份。
- 定期进行恢复测试。
- 设置备份保留周期。
- 限制备份访问权限。

MVP 初期恢复目标：

- RPO：24小时。
- RTO：4小时。

上述为建议目标，需通过恢复演练验证。

## 25.5 后期扩展架构

当业务规模达到单体系统瓶颈时，
可逐步拆分为：

- API Gateway。
- Exam Service。
- Compliance Service。
- Data Collection Service。
- Notification Service。
- User Service。

后期可引入：

- Redis。
- RabbitMQ / Kafka。
- Elasticsearch / OpenSearch。
- Kubernetes。
- Distributed Task Scheduler。

不应在未出现实际扩展需求时
提前引入全部分布式基础设施。

---

# 26. 测试策略（Testing Strategy）

## 26.1 单元测试

使用 JUnit 5。

测试：

- 日期解析。
- 时区转换。
- 考试名称映射。
- 报名方式映射。
- HTML 解析。
- JSON 解析。
- 字段校验。
- 去重规则。
- 变更检测。
- 通知时间计算。

## 26.2 集成测试

使用：

- Spring Boot Test。
- Testcontainers。
- WireMock。

测试：

- PostgreSQL 数据访问。
- REST API。
- 数据源适配器。
- 采集失败处理。
- 数据库事务。
- Outbox 事件处理。
- 通知任务重试。

## 26.3 数据源回归测试

为各数据适配器建立：

- 经许可保存的测试样本。
- 人工构造的 HTML。
- 人工构造的 JSON。
- 模拟 PDF 文件。
- 预期标准化结果。
- 解析规则版本。

网站结构变化时，
通过回归测试验证适配器是否仍然有效。

测试过程优先使用本地模拟数据，
避免频繁访问真实考试机构服务器。

## 26.4 合规测试

必须验证：

- 未审核数据源不能启动采集。
- 禁止访问路径无法被请求。
- 权限撤销后自动采集停止。
- 授权过期后自动采集停止。
- 再发布权限不足的数据不会对外展示。
- 不允许商业使用的数据不会进入对应商业服务。
- 管理员不能通过手动任务绕过权限检查。
- 数据下架后相关缓存及公开接口同步更新。

## 26.5 数据准确性测试

必须覆盖：

- 未公布报名开始日期。
- 仅公布报名日期而没有具体时间。
- 不同国家时区。
- 夏令时变化。
- 多个报名时间窗口。
- 同一城市同一天的不同考试场次。
- 考试延期。
- 考试取消。
- 官方数据源冲突。
- 数据源暂时不可用。
- 数据源部分返回。
- 页面结构变化。
- 全国考试日期未关联到具体考点。

## 26.6 安全测试

包括：

- SSRF。
- SQL Injection。
- XSS。
- CSRF。
- Authentication Bypass。
- Broken Access Control。
- Rate Limit Bypass。
- Malicious File Upload。
- DNS Rebinding。
- Prompt Injection。

## 26.7 通知测试

包括：

- 同一通知重复处理。
- 报名时间发生变化。
- 用户取消订阅。
- 数据源授权被撤销。
- 考试取消后旧提醒停止。
- 邮件发送失败重试。
- 系统重启后恢复通知任务。
- 日期精度不足时禁止精确开放提醒。

---

# 27. 开发计划（Development Roadmap）

## Phase 0 — Data Source Research

目标：

建立合法、稳定的数据来源。

任务：

- 调查六种语言考试的官方信息渠道。
- 检查官方 API。
- 联系考试机构。
- 申请必要的数据授权。
- 调查数据源结构。
- 建立数据源合规清单。
- 获取合法测试样本。
- 验证数据完整性。

交付：

    DATA_SOURCE_REGISTRY.md
    LEGAL_COMPLIANCE.md

## Phase 1 — Core Infrastructure

目标：

建立通用考试数据模型及后端基础架构。

任务：

- Spring Boot 项目初始化。
- PostgreSQL 初始化。
- MyBatis 配置。
- Flyway 数据库迁移。
- 考试类别模块。
- 考试组织方模块。
- 考试类型模块。
- 考试场次模块。
- 数据源管理模块。
- 合规管理模块。

## Phase 2 — Data Collection MVP

目标：

完成第一个经过审核的数据源接入。

任务：

- 统一的 Chrome 采集通道与访问控制。
- 数据采集适配器。
- HTML / PDF 解析。
- 数据标准化。
- 数据校验。
- 数据去重。
- 数据变更检测。
- 定时任务。

如果真实数据源尚未获得适当许可，
则使用人工构造的数据及 Mock Server 完成开发。

## Phase 3 — Web Application

目标：

提供基础用户查询功能。

任务：

- 考试列表。
- 考试搜索。
- 考试详情。
- 国家及城市筛选。
- 考试日期筛选。
- 官方报名链接。
- 考试日历。
- 数据来源展示。

## Phase 4 — User Subscription

目标：

实现系统核心的报名追踪及提醒能力。

任务：

- 用户账户。
- 用户订阅。
- 通知规则。
- Email Notification。
- 站内通知。
- 通知去重。
- 数据变更提醒。
- ICS 日历导出。

## Phase 5 — Multiple Language Exams

目标：

扩展到多个获准接入的语言考试。

候选考试：

- Goethe。
- TestDaF。
- TOPIK。
- IELTS。
- TOEFL。
- telc。

每个考试独立进行数据源审核及接入测试。

## Phase 6 — Universal Exam Platform

目标：

扩展至其他公开考试类别。

候选考试：

- SAT。
- GRE。
- GMAT。
- CPA。
- CFA。
- PMP。
- IT Certification。
- Government Examination。
- Vocational Examination。

## Phase 7 — Advanced Features

可选功能：

- iOS Application。
- Android Application。
- Web Push。
- Telegram Bot。
- AI Assisted Data Extraction。
- Examination Planning。
- Examination Center Portal。
- Organizer Data Submission。
- Authorized Partner API。
- 多语言搜索。
- 高级考试规划。

---

# 28. MVP 验收标准（Acceptance Criteria）

MVP 应满足以下条件：

- [ ] 至少完成一个合法数据源的真实接入。
- [ ] 已建立数据源合规审核机制。
- [ ] 未经审核的数据源无法自动采集。
- [ ] 支持通用考试数据模型。
- [ ] 支持至少一种结构化或非结构化数据解析。
- [ ] 支持考试日期与报名日期的独立存储。
- [ ] 支持多报名时间窗口。
- [ ] 支持未知报名时间。
- [ ] 支持日期精度管理。
- [ ] 支持不同时区。
- [ ] 支持国家及城市筛选。
- [ ] 支持官方报名链接展示。
- [ ] 支持数据自动去重。
- [ ] 支持数据变更检测。
- [ ] 支持考试订阅。
- [ ] 支持邮件报名提醒。
- [ ] 支持通知任务去重。
- [ ] 支持数据来源追溯。
- [ ] 支持管理员人工核验。
- [ ] 支持数据源紧急停用。
- [ ] 支持用户纠错。
- [ ] 支持数据权利人投诉及下架。
- [ ] 通过核心功能及安全测试。
- [ ] 不采集实时剩余考位。
- [ ] 不采集第三方考生个人信息。
- [ ] 不提供自动报名及抢考位功能。

---

# 29. 风险分析（Risk Analysis）

| Risk                   | Level  | Mitigation                 |
| ---------------------- | ------ | -------------------------- |
| 数据采集未获得许可     | HIGH   | 数据源审核及授权管理       |
| 数据再发布权限不足     | HIGH   | 独立发布权限检查           |
| 欧盟数据库权利纠纷     | HIGH   | 限制数据范围及法律审查     |
| 网站结构发生变化       | HIGH   | 适配器隔离及回归测试       |
| 考试日期识别错误       | HIGH   | 确定性校验及人工审核       |
| 官方报名时间临时修改   | HIGH   | 变更检测及提醒重新调度     |
| 数据源暂时不可用       | MEDIUM | 缓存、退避及过期状态       |
| 重复考试记录           | MEDIUM | 稳定标识及去重规则         |
| 数据来源之间发生冲突   | MEDIUM | 多来源核验                 |
| 用户未收到通知         | MEDIUM | 重试及多渠道通知           |
| 重复发送通知           | MEDIUM | 幂等控制                   |
| SSRF 攻击              | HIGH   | 统一网络访问控制           |
| 恶意 PDF 或 Excel 文件 | HIGH   | 文件隔离及资源限制         |
| AI 提取错误            | HIGH   | 禁止直接发布未经核验的结果 |
| 用户个人信息泄露       | HIGH   | 权限控制及最小化处理       |
| 商标使用纠纷           | MEDIUM | 独立品牌及必要识别性使用   |
| 全球法律差异           | HIGH   | 按司法管辖区及数据源审查   |

风险等级为初步项目工程评估，
并非对具体行为的正式法律判断。

---

# 30. 项目边界与待确认事项

以下内容尚未完成实际验证：

- 各考试机构是否存在适用的公开日程 API。
- 各考试机构是否提供合作伙伴数据接口。
- 各考试网站是否允许自动化采集。
- 各数据源是否允许长期存储。
- 各数据源是否允许公开再发布。
- 各数据源是否允许商业使用。
- 各考试机构实际网页及接口结构。
- 各数据源的信息更新频率。
- 各考试场次的字段完整程度。
- 项目正式运营主体及运营司法管辖区。
- 项目的商业模式。
- 项目名称及商标可用性。
- 项目域名可用性。
- 实际服务器资源需求。
- 系统负载及性能测试结果。

未完成的事项应保持 UNKNOWN 或 PENDING_REVIEW 状态，
不得视为已经获得授权或完成验证。

---

# 31. 参考法律与技术规范（References）

## 31.1 中国大陆

中华人民共和国数据安全法：

https://www.cac.gov.cn/2021-06/11/c_1624994566919140.htm

中华人民共和国反不正当竞争法（2025年修订）：

https://www.spp.gov.cn/tt/202506/t20250627_699860.shtml

## 31.2 欧盟

Directive 96/9/EC on the Legal Protection of Databases：

https://eur-lex.europa.eu/eli/dir/1996/9/oj

General Data Protection Regulation：

https://eur-lex.europa.eu/eli/reg/2016/679/oj

## 31.3 美国

U.S. Copyright Office — What Does Copyright Protect?

https://www.copyright.gov/help/faq/faq-protect.html

## 31.4 技术标准

RFC 9309 — Robots Exclusion Protocol：

https://www.rfc-editor.org/rfc/rfc9309.html

RFC 5545 — Internet Calendaring and Scheduling：

https://www.rfc-editor.org/rfc/rfc5545.html

RFC 3339 — Date and Time on the Internet：

https://www.rfc-editor.org/rfc/rfc3339.html

RFC 9110 — HTTP Semantics：

https://www.rfc-editor.org/rfc/rfc9110.html

RFC 9457 — Problem Details for HTTP APIs：

https://www.rfc-editor.org/rfc/rfc9457.html

IANA Time Zone Database：

https://www.iana.org/time-zones

OWASP：

https://owasp.org/

---

# 32. 项目总结（Conclusion）

ExamTracker 是一个面向全球公开考试的
信息聚合、日程管理及报名提醒平台。

项目核心不是考试报名自动化，
也不是实时考位监控，
而是建立一个统一、准确、合规且可扩展的
公开考试信息基础设施。

系统核心技术包括：

- Web Data Collection。
- Data Source Adapter Pattern。
- ETL Data Processing。
- Data Normalization。
- Data Validation。
- Data Deduplication。
- Change Detection。
- Task Scheduling。
- Event-driven Notification。
- REST API。
- Compliance Management。

系统的核心资产包括：

1. 合法且稳定的数据来源。
2. 通用考试数据模型。
3. 可扩展的数据源适配器。
4. 准确的数据标准化机制。
5. 可靠的考试变更追踪能力。
6. 个性化的用户订阅及提醒系统。

项目应遵循：

Compliance First.
Official Source First.
Accuracy First.

在确保数据采集合规、数据准确及用户隐私安全的
前提下，逐步从语言考试扩展到其他公开考试类别。

---

END OF DOCUMENT