# AI Rezeption 架构与流程图

[详细设计](AI_REZEPTION_DESIGN.md) · [双人分工](AI_REZEPTION_WORK_SPLIT.md)

## 1. 模块架构

```mermaid
flowchart LR
  User["匿名用户"]
  subgraph Vue["Vue 公开站点"]
    Home["筛选首页"]
    Chat["AI Rezeption 对话页"]
    Store["标签页会话存储"]
    Cards["现有考试卡片 · 考点卡片"]
    Home --- Chat
    Chat <--> Store
    Chat --> Cards
  end
  subgraph Spring["Spring Boot"]
    Turn["对话接口与流程控制"]
    Resolve["目录匹配 · 日期解析 · 条件校验"]
    Public["公开场次查询"]
    Centers["考点查询"]
    Maintain["考点关联维护"]
    Turn --> Resolve
    Resolve --> Public
    Resolve --> Centers
    Centers --> Public
  end
  Model["本地模型 · Gemma 4 候选"]
  DB[("MySQL · 目录、场次、报名窗口、来源及考点关联")]
  Admin["现有管理员后台"]

  User --> Home
  User --> Chat
  Chat <-->|"本轮文字、已确认条件与结构化结果"| Turn
  Home <-->|"公开场次 API"| Public
  Chat -->|"加载更多场次"| Public
  Turn <-->|"最小上下文和候选条件"| Model
  Resolve --> DB
  Public --> DB
  Centers --> DB
  Admin --> Maintain
  Maintain --> DB
```

## 2. 一轮对话

```mermaid
flowchart TD
  Start["用户输入，携带上一轮已确认条件"] --> Infer["本地模型解析本轮意图"]
  Infer --> ModelOK{"推理成功且输出可解析？"}
  ModelOK -->|否| Error["保留输入，显示重试与筛选入口"]
  ModelOK -->|是| Intent{"本轮意图"}
  Intent -->|重置| Reset["清除查询和待澄清条件"]
  Intent -->|超出范围| Outside["说明该信息超出系统范围"]
  Intent -->|查询或补充条件| Merge["合并条件，解析日期，核对公开目录"]
  Merge --> Ready{"必需条件明确且有效？"}
  Ready -->|否| Ask["只追问一项，保留已确认条件"]
  Ask --> Reply["用户补充或选择"]
  Reply --> Start
  Ready -->|是| Query["执行公开查询：场次或考点"]
  Query --> QueryOK{"查询成功？"}
  QueryOK -->|否| Error
  QueryOK -->|是| Found{"有匹配场次或考点？"}
  Found -->|有场次| Exams["显示查询条件和总数，先展示 5 张考试卡片"]
  Found -->|有考点| Centers["展示考点卡片及当前场次状态"]
  Found -->|无结果| Empty["说明原条件下的结果，提示一个可选调整"]
  Exams --> More["可加载更多，沿用该条结果的查询条件"]
  More -->|"使用缓存或公开场次接口"| Exams
  Empty -->|"用户确认调整"| Start
  Exams -->|"用户继续追问"| Start
  Centers -->|"用户继续追问"| Start
  Error -->|"使用原输入重试"| Start
  Error -->|"使用筛选查询"| Home["筛选首页，带入最后一次已确认的条件"]
```

## 3. 考点证据判定

```mermaid
flowchart TD
  Input["考试类别、适用等级和地点已明确"] --> Active["列出符合条件的已启用考点"]
  Active --> Current{"有同考点同类别、等级的公开当前场次？"}
  Current -->|有| Link["记录考点与场次的关联"]
  Link --> DateMatch{"存在符合所选日期的场次？"}
  DateMatch -->|是或未限制日期| Card["显示考点与对应场次入口"]
  DateMatch -->|否| Filtered["显示考点，标注所选日期暂无场次"]
  Current -->|无| Verified{"有核验关联或明确已举行的证据？"}
  Verified -->|有| NoCurrent["显示考点，标注暂无当前场次"]
  Verified -->|无| NoProof["该考点不进入指定考试的结果"]
  NoProof --> Empty{"筛选后没有可确认的考点？"}
  Empty -->|是| Fallback["提示暂未查到可确认考点，可选择查看同城目录"]
  Empty -->|否| Others["展示其余已确认考点"]
```

归档时间只说明场次进入历史。已取消、延期未定或仅有地理目录的记录均不足以单独确认考试关联。
