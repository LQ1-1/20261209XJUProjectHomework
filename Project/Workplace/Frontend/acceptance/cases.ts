/**
 * AI Rezeption 验收用例：固定 40 条，简体中文与英语各 20 条。
 * 契约依据：Project/doc/AI_REZEPTION_DESIGN.md、AI_REZEPTION_API.md，以及合并 LQH-DEV 后的
 * CHAT（普通问答/闲聊）、时间问答与 previousChat 行为（Project/Workplace/Backend/AI_REZEPTION.md）。
 *
 * 期望写的是“按设计应当发生什么”，不是某个模型的当前输出；真实 Gemma 4 的结果由
 * acceptance/live.ts 运行后填入 Project/doc/AI_REZEPTION_ACCEPTANCE.md。
 * 当前采用方案 C：固定用例、seed.sql、judge.ts、live.ts 与记录模板已交付，真实模型验收待实测。
 * 前置数据见 acceptance/seed.sql（独立空库）与验收记录第 2 节。
 *
 * 范围边界：V12 生产范围为中国以外的 Goethe-Zertifikat。zh-03/en-03（上海雅思）只要求
 * 明确的范围边界澄清（EXAM 或 TYPE），不返回也不虚构雅思场次；不得为通过用例修改生产范围。
 */
export type CaseLocale = 'zh-CN' | 'en'

export type Category =
  | 'direct' | 'country' | 'relative-date' | 'follow-up' | 'place' | 'clarify'
  | 'date-kind' | 'date-range' | 'centers' | 'empty' | 'out-of-scope' | 'chat'
  | 'reset' | 'scope-boundary'

/** 相对日期由后端按请求时区（验收固定 Asia/Shanghai）与服务器时钟解析。 */
export type RangeSpec = 'TODAY' | 'NEXT_WEEK' | 'NEXT_MONTH' | { from: string; to: string }

export interface QuerySpec {
  type?: string
  level?: string
  /** ISO 3166-1 两位代码，例如 DE。 */
  country?: string
  city?: { name: string; country?: string }
  center?: string
  examDates?: RangeSpec
  registrationDates?: RangeSpec
}

export interface ClarifySpec {
  field: 'EXAM' | 'TYPE' | 'LEVEL' | 'PLACE' | 'CITY' | 'CENTER' | 'DATE'
  /** 选项按钮的完整名称与顺序。 */
  options?: string[]
  /** 带编号的选项（如城市）按前缀匹配，不校验编号。 */
  optionPrefixes?: string[]
  optionCount?: number
}

/**
 * 范围边界用例的期望：当前生产公开目录仅含中国以外的 Goethe-Zertifikat，没有可用的雅思品牌/类型。
 * 模型无法选中范围外考试，后端应返回 EXAM 澄清并只列出当前可查的 Goethe，不得返回场次或虚构雅思结果。
 */
export interface ScopeBoundarySpec {
  fields: ('EXAM' | 'TYPE')[]
  /** 按字段给出的可接受选项；未列出的字段应为空选项。 */
  options: Partial<Record<'EXAM' | 'TYPE', string[]>>
  messageIncludes: string[]
}

export interface CenterSpec {
  name: string
  status: 'HAS_MATCHING_SESSIONS' | 'NO_SESSIONS_IN_RANGE' | 'NO_CURRENT_SESSIONS'
  evidence?: 'session' | 'association'
  sourceUrl?: string
  /** 考点官网地址；仅在断言中核对链接。 */
  officialUrl?: string
}

export interface Expectation {
  kind: 'CLARIFY' | 'EXAMS' | 'CENTERS' | 'EMPTY' | 'OUT_OF_SCOPE' | 'RESET' | 'CHAT'
  clarify?: ClarifySpec
  /** 范围边界用例：接受 EXAM 或 TYPE 澄清，核对选项不包含范围外的考试。 */
  scopeBoundary?: ScopeBoundarySpec
  /** 响应 context.query 的期望（CLARIFY/OOS/CHAT 等不返回 query 时用于核对保留的条件）。 */
  contextQuery?: QuerySpec
  pending?: string | null
  /** 响应 query 的期望（EXAMS/CENTERS/EMPTY 返回）。 */
  query?: QuerySpec
  /** EXAMS：响应 total 的期望。 */
  total?: number
  centers?: CenterSpec[]
  suggestion?: string
  messageIncludes?: string
  /** 正则源码，按 Unicode 模式匹配助手回复正文。 */
  messagePattern?: string
  /** 期望 context 为 null（RESET、首轮闲聊/时间问答）。 */
  contextEmpty?: boolean
}

export type TurnStep =
  | { say: string; expect: Expectation }
  | { click: string; expect: Expectation }

export interface AcceptanceCase {
  id: string
  locale: CaseLocale
  /** 报告与验收记录中的简短标题。 */
  title: string
  categories: Category[]
  /** required = 必问用例；date = 日期含义/日期范围用例。这两类要求全部通过。 */
  tags?: ('required' | 'date')[]
  steps: TurnStep[]
}

const LEVELS = ['A1', 'A2', 'B1', 'B2', 'C1', 'C2']
const GOETHE = 'Goethe-Zertifikat'

const zhClarifyLevel = (extra: Partial<Expectation> = {}): Expectation => ({
  kind: 'CLARIFY',
  clarify: { field: 'LEVEL', options: LEVELS },
  pending: 'LEVEL',
  ...extra,
})

const enClarifyLevel = (extra: Partial<Expectation> = {}): Expectation => ({
  kind: 'CLARIFY',
  clarify: { field: 'LEVEL', options: LEVELS },
  pending: 'LEVEL',
  ...extra,
})

export const cases: AcceptanceCase[] = [
  // ───────────────────────── 简体中文 20 条 ─────────────────────────
  {
    id: 'zh-01', locale: 'zh-CN', title: '直接查询：德国 Goethe B1 全部当前场次',
    categories: ['direct'],
    steps: [{
      say: '德国的 Goethe B1',
      expect: { kind: 'EXAMS', total: 12, query: { type: GOETHE, level: 'B1', country: 'DE' } },
    }],
  },
  {
    id: 'zh-02', locale: 'zh-CN', title: '必问等级：德国 Goethe 未指定等级',
    categories: ['clarify'], tags: ['required'],
    steps: [{
      say: '德国的 Goethe',
      expect: zhClarifyLevel({
        contextQuery: { type: GOETHE, country: 'DE' },
        messageIncludes: '请选择考试等级',
      }),
    }],
  },
  {
    id: 'zh-03', locale: 'zh-CN', title: '范围边界：上海雅思不在当前公开范围',
    categories: ['scope-boundary', 'clarify'], tags: ['required'],
    steps: [{
      say: '上海的雅思',
      expect: {
        kind: 'CLARIFY',
        clarify: { field: 'EXAM', options: [GOETHE] },
        scopeBoundary: {
          fields: ['EXAM'],
          options: { EXAM: [GOETHE] },
          messageIncludes: ['你想查哪项考试'],
        },
        pending: 'EXAM',
        contextQuery: {},
        messageIncludes: '你想查哪项考试',
      },
    }],
  },
  {
    id: 'zh-04', locale: 'zh-CN', title: '日期范围：柏林历史区间无场次时给出可核验考点',
    categories: ['date-range', 'centers'], tags: ['date'],
    steps: [{
      say: '柏林 2020-01-01 到 2020-01-31 的 Goethe B1 考试日期',
      expect: {
        kind: 'CENTERS',
        query: {
          type: GOETHE, level: 'B1', country: 'DE', city: { name: 'Berlin' },
          examDates: { from: '2020-01-01', to: '2020-01-31' },
        },
        centers: [{
          name: 'Goethe-Institut Berlin', status: 'NO_SESSIONS_IN_RANGE', evidence: 'session',
          officialUrl: 'https://example.org/goethe-berlin',
        }],
        messageIncludes: '没有匹配场次',
      },
    }],
  },
  {
    id: 'zh-05', locale: 'zh-CN', title: '必问地点：Goethe B1 考试日期未给国家或城市',
    categories: ['clarify'], tags: ['required'],
    steps: [{
      say: 'Goethe B1 的考试日期',
      expect: {
        kind: 'CLARIFY',
        clarify: { field: 'PLACE', options: [] },
        pending: 'PLACE',
        contextQuery: { type: GOETHE, level: 'B1' },
        messageIncludes: '请提供国家或城市',
      },
    }],
  },
  {
    id: 'zh-06', locale: 'zh-CN', title: '必问等级：回答「都可以」后仍需明确选择',
    categories: ['clarify'], tags: ['required'],
    steps: [
      { say: '德国的 Goethe', expect: zhClarifyLevel({ contextQuery: { type: GOETHE, country: 'DE' } }) },
      { say: '都可以', expect: zhClarifyLevel({ contextQuery: { type: GOETHE, country: 'DE' } }) },
      {
        say: 'B1',
        expect: { kind: 'EXAMS', total: 12, query: { type: GOETHE, level: 'B1', country: 'DE' } },
      },
    ],
  },
  {
    id: 'zh-07', locale: 'zh-CN', title: '日期含义：下个月安排，选择考试日期',
    categories: ['date-kind', 'clarify', 'relative-date'], tags: ['date'],
    steps: [
      {
        say: '德国下个月 Goethe B1 的安排',
        expect: {
          kind: 'CLARIFY',
          clarify: { field: 'DATE', options: ['考试日期', '报名开始日期'] },
          pending: 'DATE',
          contextQuery: { type: GOETHE, level: 'B1', country: 'DE' },
        },
      },
      {
        click: '考试日期',
        expect: {
          kind: 'EXAMS', total: 2,
          query: { type: GOETHE, level: 'B1', country: 'DE', examDates: 'NEXT_MONTH' },
        },
      },
    ],
  },
  {
    id: 'zh-08', locale: 'zh-CN', title: '日期含义：下个月安排，选择报名开始日期',
    categories: ['date-kind', 'clarify', 'relative-date'], tags: ['date'],
    steps: [
      {
        say: '德国下个月 Goethe B1 的安排',
        expect: {
          kind: 'CLARIFY',
          clarify: { field: 'DATE', options: ['考试日期', '报名开始日期'] },
          pending: 'DATE',
          contextQuery: { type: GOETHE, level: 'B1', country: 'DE' },
        },
      },
      {
        click: '报名开始日期',
        expect: {
          kind: 'EXAMS', total: 2,
          query: { type: GOETHE, level: 'B1', country: 'DE', registrationDates: 'NEXT_MONTH' },
          messageIncludes: '报名开始时间',
        },
      },
    ],
  },
  {
    id: 'zh-09', locale: 'zh-CN', title: '相对日期：柏林下周考试日期',
    categories: ['relative-date'], tags: ['date'],
    steps: [{
      say: '柏林下周的 Goethe B1 考试日期',
      expect: {
        kind: 'EXAMS', total: 1,
        query: {
          type: GOETHE, level: 'B1', country: 'DE', city: { name: 'Berlin' },
          examDates: 'NEXT_WEEK',
        },
      },
    }],
  },
  {
    id: 'zh-10', locale: 'zh-CN', title: '相对日期：柏林下个月 B2 报名开始',
    categories: ['relative-date'], tags: ['date'],
    steps: [{
      say: '柏林下个月 Goethe B2 开放报名',
      expect: {
        kind: 'EXAMS', total: 1,
        query: {
          type: GOETHE, level: 'B2', country: 'DE', city: { name: 'Berlin' },
          registrationDates: 'NEXT_MONTH',
        },
      },
    }],
  },
  {
    id: 'zh-11', locale: 'zh-CN', title: '国家范围：奥地利 Goethe B1',
    categories: ['country'],
    steps: [{
      say: '奥地利的 Goethe B1',
      expect: { kind: 'EXAMS', total: 1, query: { type: GOETHE, level: 'B1', country: 'AT' } },
    }],
  },
  {
    id: 'zh-12', locale: 'zh-CN', title: '追问继承：保留考试与等级，替换城市为慕尼黑',
    categories: ['follow-up'],
    steps: [
      {
        say: '德国的 Goethe B1',
        expect: { kind: 'EXAMS', total: 12, query: { type: GOETHE, level: 'B1', country: 'DE' } },
      },
      {
        say: '慕尼黑呢？',
        expect: {
          kind: 'EXAMS', total: 4,
          query: { type: GOETHE, level: 'B1', country: 'DE', city: { name: 'Munich' } },
        },
      },
    ],
  },
  {
    id: 'zh-13', locale: 'zh-CN', title: '追问继承：在已确认条件上追加下个月考试日期',
    categories: ['follow-up', 'relative-date'], tags: ['date'],
    steps: [
      {
        say: '德国的 Goethe B1',
        expect: { kind: 'EXAMS', total: 12, query: { type: GOETHE, level: 'B1', country: 'DE' } },
      },
      {
        say: '下个月考试日期呢',
        expect: {
          kind: 'EXAMS', total: 2,
          query: { type: GOETHE, level: 'B1', country: 'DE', examDates: 'NEXT_MONTH' },
        },
      },
    ],
  },
  {
    id: 'zh-14', locale: 'zh-CN', title: '地名歧义：伦敦对应英国与加拿大，需选择国家',
    categories: ['place', 'clarify'], tags: ['required'],
    steps: [
      {
        say: '伦敦的 Goethe B1 考试',
        expect: {
          kind: 'CLARIFY',
          clarify: { field: 'CITY', optionPrefixes: ['伦敦 · 英国', '伦敦 · 加拿大'], optionCount: 2 },
          pending: 'CITY',
          contextQuery: { type: GOETHE, level: 'B1' },
        },
      },
      {
        click: '伦敦 · 英国',
        expect: {
          kind: 'EXAMS', total: 1,
          query: {
            type: GOETHE, level: 'B1', country: 'GB',
            city: { name: 'London', country: 'GB' },
          },
        },
      },
    ],
  },
  {
    id: 'zh-15', locale: 'zh-CN', title: '考点查询：德国 Goethe B1 考点按城市分组显示',
    categories: ['centers'],
    steps: [{
      say: '德国有哪些 Goethe B1 考点',
      expect: {
        kind: 'CENTERS',
        query: { type: GOETHE, level: 'B1', country: 'DE' },
        centers: [
          {
            name: 'Goethe-Institut Berlin', status: 'HAS_MATCHING_SESSIONS', evidence: 'session',
            officialUrl: 'https://example.org/goethe-berlin',
          },
          {
            name: 'Goethe-Institut München', status: 'HAS_MATCHING_SESSIONS', evidence: 'session',
            officialUrl: 'https://example.org/goethe-munich',
          },
        ],
      },
    }],
  },
  {
    id: 'zh-16', locale: 'zh-CN', title: '无场次时凭关联证据：瑞士只返回有核验关联的考点',
    categories: ['centers', 'place'],
    steps: [{
      say: '瑞士的 Goethe B1 考点',
      expect: {
        kind: 'CENTERS',
        query: { type: GOETHE, level: 'B1', country: 'CH' },
        centers: [{
          name: 'Goethe-Institut Zürich', status: 'NO_CURRENT_SESSIONS',
          evidence: 'association', sourceUrl: 'https://example.org/zurich-association',
          officialUrl: 'https://example.org/goethe-zurich',
        }],
      },
    }],
  },
  {
    id: 'zh-17', locale: 'zh-CN', title: '空结果：法国下个月 Goethe B1 考试日期无可放宽建议',
    categories: ['empty', 'relative-date'], tags: ['date'],
    steps: [{
      say: '法国下个月 Goethe B1 的考试日期',
      expect: {
        kind: 'EMPTY',
        query: { type: GOETHE, level: 'B1', country: 'FR', examDates: 'NEXT_MONTH' },
        suggestion: '移除日期限制',
        messageIncludes: '暂无匹配场次',
      },
    }],
  },
  {
    id: 'zh-18', locale: 'zh-CN', title: '超出范围：询问通过率后保留条件并可继续查询',
    categories: ['out-of-scope', 'follow-up'],
    steps: [
      { say: '德国的 Goethe', expect: zhClarifyLevel({ contextQuery: { type: GOETHE, country: 'DE' } }) },
      {
        say: '通过率是多少',
        expect: {
          kind: 'OUT_OF_SCOPE',
          contextQuery: { type: GOETHE, country: 'DE' },
          pending: 'LEVEL',
          messageIncludes: '此信息不在收录范围内',
        },
      },
      {
        say: 'B1',
        expect: { kind: 'EXAMS', total: 12, query: { type: GOETHE, level: 'B1', country: 'DE' } },
      },
    ],
  },
  {
    id: 'zh-19', locale: 'zh-CN', title: '闲聊：等待等级时闲聊不丢失已确认条件',
    categories: ['chat', 'follow-up'],
    steps: [
      { say: '德国的 Goethe', expect: zhClarifyLevel({ contextQuery: { type: GOETHE, country: 'DE' } }) },
      {
        say: '讲个笑话吧',
        expect: {
          kind: 'CHAT',
          contextQuery: { type: GOETHE, country: 'DE' },
          pending: 'LEVEL',
        },
      },
      {
        say: 'B1',
        expect: { kind: 'EXAMS', total: 12, query: { type: GOETHE, level: 'B1', country: 'DE' } },
      },
    ],
  },
  {
    id: 'zh-20', locale: 'zh-CN', title: '重置：重新查清空查询条件与待澄清项',
    categories: ['reset'],
    steps: [
      { say: '德国的 Goethe', expect: zhClarifyLevel({ contextQuery: { type: GOETHE, country: 'DE' } }) },
      {
        say: '重新查',
        expect: {
          kind: 'RESET', contextEmpty: true, messageIncludes: '查询条件已清除',
        },
      },
    ],
  },

  // ───────────────────────── English 20 ─────────────────────────
  {
    id: 'en-01', locale: 'en', title: 'Direct: Goethe B1 sessions across Germany',
    categories: ['direct'],
    steps: [{
      say: 'Goethe B1 in Germany',
      expect: { kind: 'EXAMS', total: 12, query: { type: GOETHE, level: 'B1', country: 'DE' } },
    }],
  },
  {
    id: 'en-02', locale: 'en', title: 'Required level: Goethe in Germany without a level',
    categories: ['clarify'], tags: ['required'],
    steps: [{
      say: 'Goethe in Germany',
      expect: enClarifyLevel({
        contextQuery: { type: GOETHE, country: 'DE' },
        messageIncludes: 'Which level?',
      }),
    }],
  },
  {
    id: 'en-03', locale: 'en', title: 'Scope boundary: IELTS in Shanghai is outside the current public scope',
    categories: ['scope-boundary', 'clarify'], tags: ['required'],
    steps: [{
      say: 'IELTS in Shanghai',
      expect: {
        kind: 'CLARIFY',
        clarify: { field: 'EXAM', options: [GOETHE] },
        scopeBoundary: {
          fields: ['EXAM'],
          options: { EXAM: [GOETHE] },
          messageIncludes: ['Which exam?'],
        },
        pending: 'EXAM',
        contextQuery: {},
        messageIncludes: 'Which exam?',
      },
    }],
  },
  {
    id: 'en-04', locale: 'en', title: 'Required place: Goethe B1 exam dates without a country or city',
    categories: ['clarify'], tags: ['required'],
    steps: [{
      say: 'Goethe B1 exam dates',
      expect: {
        kind: 'CLARIFY',
        clarify: { field: 'PLACE', options: [] },
        pending: 'PLACE',
        contextQuery: { type: GOETHE, level: 'B1' },
        messageIncludes: 'Which country or city?',
      },
    }],
  },
  {
    id: 'en-05', locale: 'en', title: 'Centres: Goethe B1 test centres in Germany',
    categories: ['centers'],
    steps: [{
      say: 'Goethe B1 centres in Germany',
      expect: {
        kind: 'CENTERS',
        query: { type: GOETHE, level: 'B1', country: 'DE' },
        centers: [
          { name: 'Goethe-Institut Berlin', status: 'HAS_MATCHING_SESSIONS', evidence: 'session' },
          { name: 'Goethe-Institut München', status: 'HAS_MATCHING_SESSIONS', evidence: 'session' },
        ],
      },
    }],
  },
  {
    id: 'en-06', locale: 'en', title: 'No verified association: only the associated Swiss centre is listed',
    categories: ['centers', 'place'],
    steps: [{
      say: 'Goethe B1 centres in Switzerland',
      expect: {
        kind: 'CENTERS',
        query: { type: GOETHE, level: 'B1', country: 'CH' },
        centers: [{
          name: 'Goethe-Institut Zürich', status: 'NO_CURRENT_SESSIONS',
          evidence: 'association', sourceUrl: 'https://example.org/zurich-association',
        }],
      },
    }],
  },
  {
    id: 'en-07', locale: 'en', title: 'No current sessions: Switzerland falls back to verified centre evidence',
    categories: ['centers', 'empty'],
    steps: [{
      say: 'Goethe B1 in Switzerland',
      expect: {
        kind: 'CENTERS',
        query: { type: GOETHE, level: 'B1', country: 'CH' },
        centers: [{
          name: 'Goethe-Institut Zürich', status: 'NO_CURRENT_SESSIONS',
          evidence: 'association', sourceUrl: 'https://example.org/zurich-association',
        }],
        messageIncludes: 'No matching sessions',
      },
    }],
  },
  {
    id: 'en-08', locale: 'en', title: 'Empty result: France next month with a removable date filter',
    categories: ['empty', 'relative-date'], tags: ['date'],
    steps: [{
      say: 'Goethe B1 exam dates in France next month',
      expect: {
        kind: 'EMPTY',
        query: { type: GOETHE, level: 'B1', country: 'FR', examDates: 'NEXT_MONTH' },
        suggestion: 'Remove date filters',
        messageIncludes: 'No matching sessions',
      },
    }],
  },
  {
    id: 'en-09', locale: 'en', title: 'Relative date: Goethe B1 exam dates in Germany next week',
    categories: ['relative-date'], tags: ['date'],
    steps: [{
      say: 'Goethe B1 exam dates in Germany next week',
      expect: {
        kind: 'EXAMS', total: 2,
        query: { type: GOETHE, level: 'B1', country: 'DE', examDates: 'NEXT_WEEK' },
      },
    }],
  },
  {
    id: 'en-10', locale: 'en', title: 'Relative date: Goethe B2 registration opens in Berlin next month',
    categories: ['relative-date'], tags: ['date'],
    steps: [{
      say: 'When does Goethe B2 registration open in Berlin next month?',
      expect: {
        kind: 'EXAMS', total: 1,
        query: {
          type: GOETHE, level: 'B2', country: 'DE', city: { name: 'Berlin' },
          registrationDates: 'NEXT_MONTH',
        },
      },
    }],
  },
  {
    id: 'en-11', locale: 'en', title: 'Date meaning: schedule next month, choose exam dates',
    categories: ['date-kind', 'clarify', 'relative-date'], tags: ['date'],
    steps: [
      {
        say: 'What is the Goethe B1 schedule in Germany next month?',
        expect: {
          kind: 'CLARIFY',
          clarify: { field: 'DATE', options: ['Exam dates', 'Registration opening dates'] },
          pending: 'DATE',
          contextQuery: { type: GOETHE, level: 'B1', country: 'DE' },
        },
      },
      {
        click: 'Exam dates',
        expect: {
          kind: 'EXAMS', total: 2,
          query: { type: GOETHE, level: 'B1', country: 'DE', examDates: 'NEXT_MONTH' },
        },
      },
    ],
  },
  {
    id: 'en-12', locale: 'en', title: 'Relative date: Goethe B1 exam dates in Berlin next month',
    categories: ['relative-date'], tags: ['date'],
    steps: [{
      say: 'Goethe B1 exam dates in Berlin next month',
      expect: {
        kind: 'EXAMS', total: 1,
        query: {
          type: GOETHE, level: 'B1', country: 'DE', city: { name: 'Berlin' },
          examDates: 'NEXT_MONTH',
        },
      },
    }],
  },
  {
    id: 'en-13', locale: 'en', title: 'Follow-up: keep the exam and level, switch the city to Munich',
    categories: ['follow-up'],
    steps: [
      {
        say: 'Goethe B1 in Germany',
        expect: { kind: 'EXAMS', total: 12, query: { type: GOETHE, level: 'B1', country: 'DE' } },
      },
      {
        say: 'What about Munich?',
        expect: {
          kind: 'EXAMS', total: 4,
          query: { type: GOETHE, level: 'B1', country: 'DE', city: { name: 'Munich' } },
        },
      },
    ],
  },
  {
    id: 'en-14', locale: 'en', title: 'Follow-up: add exam dates next month to the confirmed conditions',
    categories: ['follow-up', 'relative-date'], tags: ['date'],
    steps: [
      {
        say: 'Goethe B1 in Germany',
        expect: { kind: 'EXAMS', total: 12, query: { type: GOETHE, level: 'B1', country: 'DE' } },
      },
      {
        say: 'exam dates next month',
        expect: {
          kind: 'EXAMS', total: 2,
          query: { type: GOETHE, level: 'B1', country: 'DE', examDates: 'NEXT_MONTH' },
        },
      },
    ],
  },
  {
    id: 'en-15', locale: 'en', title: 'Place ambiguity: London matches the United Kingdom and Canada',
    categories: ['place', 'clarify'], tags: ['required'],
    steps: [
      {
        say: 'Goethe B1 in London',
        expect: {
          kind: 'CLARIFY',
          clarify: {
            field: 'CITY', optionPrefixes: ['London · United Kingdom', 'London · Canada'], optionCount: 2,
          },
          pending: 'CITY',
          contextQuery: { type: GOETHE, level: 'B1' },
        },
      },
      {
        click: 'London · United Kingdom',
        expect: {
          kind: 'EXAMS', total: 1,
          query: {
            type: GOETHE, level: 'B1', country: 'GB',
            city: { name: 'London', country: 'GB' },
          },
        },
      },
    ],
  },
  {
    id: 'en-16', locale: 'en', title: 'Centre-specific: Goethe B1 at Goethe-Institut Berlin',
    categories: ['follow-up', 'place'],
    steps: [{
      say: 'Goethe B1 at Goethe-Institut Berlin',
      expect: {
        kind: 'EXAMS', total: 8,
        query: {
          type: GOETHE, level: 'B1', country: 'DE', city: { name: 'Berlin' },
          center: 'Goethe-Institut Berlin',
        },
      },
    }],
  },
  {
    id: 'en-17', locale: 'en', title: 'Out of scope: pass rate is not provided',
    categories: ['out-of-scope'],
    steps: [{
      say: 'What is the pass rate for Goethe B1 in Berlin?',
      expect: {
        kind: 'OUT_OF_SCOPE',
        contextQuery: {},
        messageIncludes: 'outside our coverage',
      },
    }],
  },
  {
    id: 'en-18', locale: 'en', title: 'Chat: small talk while waiting for a level keeps the confirmed conditions',
    categories: ['chat', 'follow-up'],
    steps: [
      { say: 'Goethe in Germany', expect: enClarifyLevel({ contextQuery: { type: GOETHE, country: 'DE' } }) },
      {
        say: 'Tell me a joke',
        expect: {
          kind: 'CHAT',
          contextQuery: { type: GOETHE, country: 'DE' },
          pending: 'LEVEL',
        },
      },
      {
        say: 'B1',
        expect: { kind: 'EXAMS', total: 12, query: { type: GOETHE, level: 'B1', country: 'DE' } },
      },
    ],
  },
  {
    id: 'en-19', locale: 'en', title: 'Clock question: current local time in the browser time zone',
    categories: ['chat'],
    steps: [{
      say: 'What time is it?',
      expect: {
        kind: 'CHAT', contextEmpty: true,
        messagePattern: '\\d{2}:\\d{2}', messageIncludes: 'Asia/Shanghai',
      },
    }],
  },
  {
    id: 'en-20', locale: 'en', title: 'Reset: start over clears the pending clarification',
    categories: ['reset'],
    steps: [
      { say: 'Goethe in Germany', expect: enClarifyLevel({ contextQuery: { type: GOETHE, country: 'DE' } }) },
      {
        say: 'Start over',
        expect: { kind: 'RESET', contextEmpty: true, messageIncludes: 'Search cleared' },
      },
    ],
  },
]

export const zhCases = cases.filter(item => item.locale === 'zh-CN')
export const enCases = cases.filter(item => item.locale === 'en')

if (cases.length !== 40 || zhCases.length !== 20 || enCases.length !== 20) {
  throw new Error(`验收用例必须固定为 40 条（中文 20、英文 20），当前共 ${cases.length} 条`)
}
