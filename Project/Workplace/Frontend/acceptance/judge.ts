/**
 * AI Rezeption 固定验收用例的纯判定与汇总逻辑。
 * 不启动浏览器、不访问网络或数据库，供 live.ts 执行器复用，也可用 npm test 单测。
 * 契约依据：Project/doc/AI_REZEPTION_DESIGN.md、AI_REZEPTION_API.md 与后端
 * TurnController / Conversation / Conditions / IntentHints / ClockReplies。
 */
import { cases, zhCases, enCases, type AcceptanceCase, type Category, type ClarifySpec, type Expectation, type QuerySpec, type RangeSpec } from './cases.ts'

export const REQUEST_TIMEOUT_MS = 10_000
export const TARGET_PASSED_CASES = 38
export const TARGET_WITHIN_MS = 3000
export const TARGET_WITHIN_RATIO = 0.95
/** 预热后的性能统计至少需要这么多场成功轮次，避免在模型未接通时用极少数钟表问答误判达标。 */
export const MIN_PERF_SAMPLES = 20
const ALL_CATEGORIES: Category[] = [
  'direct', 'country', 'relative-date', 'follow-up', 'place', 'clarify', 'date-kind',
  'date-range', 'centers', 'empty', 'out-of-scope', 'chat', 'reset', 'scope-boundary',
]

// ───────────────────────── 响应形状（只声明验收需要的字段） ─────────────────────────

export interface ResponseQuery {
  languageIds?: (number | string)[] | null
  brandIds?: (number | string)[] | null
  typeIds?: (number | string)[] | null
  levelIds?: (number | string)[] | null
  countryIds?: (number | string)[] | null
  cityIds?: (number | string)[] | null
  centerIds?: (number | string)[] | null
  statuses?: string[] | null
  examFrom?: string | null
  examTo?: string | null
  registrationFrom?: string | null
  registrationTo?: string | null
  scope?: string
  sort?: string
  page?: number
  size?: number
}

export interface ResponseContext {
  query?: ResponseQuery | null
  goal?: string
  pending?: string | null
  unresolved?: string | null
  missingPlace?: string | null
}

export interface ResponseCenter {
  centerId?: number
  name?: string
  cityId?: number
  cityName?: string
  countryId?: number
  countryName?: string
  officialUrl?: string | null
  sessionAvailability?: string
  evidence?: { sessionId?: number | null; sourceUrl?: string | null; verifiedAt?: string | null }
}

export interface ResponseBody {
  kind?: string
  message?: string
  context?: ResponseContext | null
  field?: string
  options?: { id?: number; name?: string }[]
  query?: ResponseQuery
  total?: number
  page?: number
  size?: number
  items?: unknown[]
  suggestion?: string
  [key: string]: unknown
}

export interface ObservedTurn {
  status: number | null
  body: unknown
  errorCode?: string | null
  requestId?: string | null
}

/** 把公开目录中的名称解析为验收库里的目录 ID。live.ts 从公开接口构建，单测使用与 seed.sql 一致的样例。 */
export interface QueryDirectory {
  type(name: string): string | undefined
  level(name: string): string | undefined
  country(code: string): string | undefined
  city(name: string, countryCode?: string): string | undefined
  center(name: string): string | undefined
  centerCity(name: string): { name: string; country: string } | undefined
}

export interface JudgeContext {
  /** 请求时区（验收固定 Asia/Shanghai）下的本地日期 YYYY-MM-DD。 */
  today: string
  directory: QueryDirectory
}

// ───────────────────────── 日期与查询期望解析 ─────────────────────────

export function todayInZone(now: Date, zone: string): string {
  const parts = new Intl.DateTimeFormat('en-US', {
    timeZone: zone, year: 'numeric', month: '2-digit', day: '2-digit',
  }).formatToParts(now)
  const get = (type: string) => parts.find(part => part.type === type)?.value
  const year = get('year'), month = get('month'), day = get('day')
  if (!year || !month || !day) throw new Error(`无法在时区 ${zone} 解析当前日期`)
  return `${year}-${month}-${day}`
}

function parseDate(value: string): { year: number; month: number; day: number } {
  const match = /^([1-9]\d{3})-(\d{2})-(\d{2})$/.exec(value)
  if (!match) throw new Error(`日期格式应为 YYYY-MM-DD：${value}`)
  const year = Number(match[1]), month = Number(match[2]), day = Number(match[3])
  const date = new Date(Date.UTC(year, month - 1, day))
  if (date.getUTCFullYear() !== year || date.getUTCMonth() !== month - 1 || date.getUTCDate() !== day)
    throw new Error(`无效日期：${value}`)
  return { year, month, day }
}

function isoDate(date: Date): string {
  return date.toISOString().slice(0, 10)
}

function utcDate(year: number, month: number, day: number): Date {
  return new Date(Date.UTC(year, month - 1, day))
}

/** 与后端 Dates.parse 一致：一周从周一开始，NEXT_WEEK 为下一个周一至周日。 */
export function resolveRange(spec: RangeSpec, today: string): { from: string; to: string } {
  if (typeof spec === 'object') return { from: spec.from, to: spec.to }
  const { year, month, day } = parseDate(today)
  const base = utcDate(year, month, day)
  if (spec === 'TODAY') return { from: today, to: today }
  if (spec === 'NEXT_WEEK') {
    const weekday = base.getUTCDay() // 0=周日, 1=周一
    const delta = ((1 - weekday + 7) % 7) || 7
    const monday = new Date(base.getTime() + delta * 86_400_000)
    return { from: isoDate(monday), to: isoDate(new Date(monday.getTime() + 6 * 86_400_000)) }
  }
  const nextYear = month === 12 ? year + 1 : year
  const nextMonth = month === 12 ? 1 : month + 1
  const first = utcDate(nextYear, nextMonth, 1)
  const last = new Date(Date.UTC(nextYear, nextMonth, 0))
  return { from: isoDate(first), to: isoDate(last) }
}

export interface NormalQuery {
  languageIds: string[]
  brandIds: string[]
  typeIds: string[]
  levelIds: string[]
  countryIds: string[]
  cityIds: string[]
  centerIds: string[]
  statuses: string[]
  examFrom: string | null
  examTo: string | null
  registrationFrom: string | null
  registrationTo: string | null
  scope: string | null
  sort: string | null
  page: number | null
  size: number | null
}

export interface ExpectedQuery {
  query: NormalQuery
  violations: string[]
}

const QUERY_DEFAULTS = {
  languageIds: [], brandIds: [], typeIds: [], levelIds: [], countryIds: [], cityIds: [], centerIds: [],
  statuses: [], examFrom: null, examTo: null, registrationFrom: null, registrationTo: null,
  scope: 'CURRENT', sort: 'EXAM_ASC', page: 1, size: 10,
} as const

function idList(value: unknown, field: string, violations: string[]): string[] {
  if (value === null || value === undefined) return []
  if (!Array.isArray(value)) {
    violations.push(`${field} 应为数组，实际为 ${JSON.stringify(value)}`)
    return []
  }
  const result: string[] = []
  for (const item of value) {
    if (typeof item === 'number' || typeof item === 'string') result.push(String(item))
    else violations.push(`${field} 含非 ID 值：${JSON.stringify(item)}`)
  }
  return result
}

function dateValue(value: unknown): string | null {
  if (value === null || value === undefined) return null
  return typeof value === 'string' ? value : `${String(value)}`
}

/** 从响应里的 query 快照取出可比较的规范化值，并报告结构错误。 */
export function normalizeQuery(raw: unknown, label = 'query'): { query: NormalQuery | null; violations: string[] } {
  const violations: string[] = []
  if (raw === null || raw === undefined) return { query: null, violations: [`${label} 缺失`] }
  if (typeof raw !== 'object' || Array.isArray(raw)) {
    return { query: null, violations: [`${label} 应为对象`] }
  }
  const value = raw as Record<string, unknown>
  const query: NormalQuery = {
    languageIds: idList(value.languageIds, `${label}.languageIds`, violations),
    brandIds: idList(value.brandIds, `${label}.brandIds`, violations),
    typeIds: idList(value.typeIds, `${label}.typeIds`, violations),
    levelIds: idList(value.levelIds, `${label}.levelIds`, violations),
    countryIds: idList(value.countryIds, `${label}.countryIds`, violations),
    cityIds: idList(value.cityIds, `${label}.cityIds`, violations),
    centerIds: idList(value.centerIds, `${label}.centerIds`, violations),
    statuses: idList(value.statuses, `${label}.statuses`, violations),
    examFrom: dateValue(value.examFrom),
    examTo: dateValue(value.examTo),
    registrationFrom: dateValue(value.registrationFrom),
    registrationTo: dateValue(value.registrationTo),
    scope: typeof value.scope === 'string' ? value.scope : null,
    sort: typeof value.sort === 'string' ? value.sort : null,
    page: typeof value.page === 'number' ? value.page : null,
    size: typeof value.size === 'number' ? value.size : null,
  }
  return { query, violations }
}

/** 按公开目录把用例里的名称期望解析为验收库 ID 与日期范围。 */
export function buildExpectedQuery(spec: QuerySpec, context: JudgeContext): ExpectedQuery {
  const violations: string[] = []
  const query: NormalQuery = {
    ...QUERY_DEFAULTS,
    languageIds: [], brandIds: [], typeIds: [], levelIds: [], countryIds: [], cityIds: [], centerIds: [],
    statuses: [], examFrom: null, examTo: null, registrationFrom: null, registrationTo: null,
  }
  if (spec.type !== undefined) {
    const id = context.directory.type(spec.type)
    if (id === undefined) violations.push(`公开目录缺少考试类型 ${spec.type}`)
    else query.typeIds = [id]
  }
  if (spec.level !== undefined) {
    const id = context.directory.level(spec.level)
    if (id === undefined) violations.push(`公开目录缺少等级 ${spec.level}`)
    else query.levelIds = [id]
  }
  if (spec.country !== undefined) {
    const id = context.directory.country(spec.country)
    if (id === undefined) violations.push(`公开目录缺少国家代码 ${spec.country}`)
    else query.countryIds = [id]
  }
  if (spec.city !== undefined) {
    const country = spec.city.country ?? spec.country
    const id = context.directory.city(spec.city.name, country)
    if (id === undefined) violations.push(`公开目录缺少城市 ${spec.city.name}${country ? `（${country}）` : ''}`)
    else query.cityIds = [id]
  }
  if (spec.center !== undefined) {
    const id = context.directory.center(spec.center)
    if (id === undefined) violations.push(`公开目录缺少考点 ${spec.center}`)
    else query.centerIds = [id]
  }
  if (spec.examDates !== undefined) {
    const range = resolveRange(spec.examDates, context.today)
    query.examFrom = range.from
    query.examTo = range.to
  }
  if (spec.registrationDates !== undefined) {
    const range = resolveRange(spec.registrationDates, context.today)
    query.registrationFrom = range.from
    query.registrationTo = range.to
  }
  return { query, violations }
}

function sameArray(a: string[], b: string[]): boolean {
  return a.length === b.length && a.every((value, index) => value === b[index])
}

export function compareQuery(expected: NormalQuery, actual: NormalQuery, label: string): string[] {
  const violations: string[] = []
  const ids: (keyof Pick<NormalQuery, 'languageIds' | 'brandIds' | 'typeIds' | 'levelIds' | 'countryIds' | 'cityIds' | 'centerIds' | 'statuses'>)[] = [
    'languageIds', 'brandIds', 'typeIds', 'levelIds', 'countryIds', 'cityIds', 'centerIds', 'statuses',
  ]
  for (const key of ids) {
    if (!sameArray(expected[key], actual[key]))
      violations.push(`${label}.${key} 期望 ${JSON.stringify(expected[key])}，实际 ${JSON.stringify(actual[key])}`)
  }
  const dates: (keyof Pick<NormalQuery, 'examFrom' | 'examTo' | 'registrationFrom' | 'registrationTo'>)[] = [
    'examFrom', 'examTo', 'registrationFrom', 'registrationTo',
  ]
  for (const key of dates) {
    if (expected[key] !== actual[key])
      violations.push(`${label}.${key} 期望 ${JSON.stringify(expected[key])}，实际 ${JSON.stringify(actual[key])}`)
  }
  const scalars: (keyof Pick<NormalQuery, 'scope' | 'sort' | 'page' | 'size'>)[] = ['scope', 'sort', 'page', 'size']
  for (const key of scalars) {
    if (expected[key] !== actual[key])
      violations.push(`${label}.${key} 期望 ${JSON.stringify(expected[key])}，实际 ${JSON.stringify(actual[key])}`)
  }
  return violations
}

function expectedQueryOf(spec: QuerySpec, context: JudgeContext, label: string): NormalQuery | null {
  const { query, violations } = buildExpectedQuery(spec, context)
  return violations.length ? null : query
}

function compareSpec(spec: QuerySpec, raw: unknown, label: string, context: JudgeContext): { violations: string[]; actual: NormalQuery | null } {
  const expected = expectedQueryOf(spec, context, label)
  const normalized = normalizeQuery(raw, label)
  const violations = [...normalized.violations]
  if (expected && normalized.query) violations.push(...compareQuery(expected, normalized.query, label))
  return { violations, actual: normalized.query }
}

// ───────────────────────── 单轮判定 ─────────────────────────

export function judgeTurn(expect: Expectation, observed: ObservedTurn, context: JudgeContext): string[] {
  const violations: string[] = []
  if (observed.status !== 200) {
    return [`HTTP ${observed.status ?? '无响应'}${observed.errorCode ? ` ${observed.errorCode}` : ''}`]
  }
  if (observed.body === null || observed.body === undefined || typeof observed.body !== 'object' || Array.isArray(observed.body))
    return ['响应体不是 JSON 对象']
  const body = observed.body as ResponseBody
  const kind = typeof body.kind === 'string' ? body.kind : null
  if (kind !== expect.kind)
    return [`kind 期望 ${expect.kind}，实际 ${JSON.stringify(kind)}（message=${JSON.stringify(body.message)}）`]

  const message = body.message
  if (typeof message !== 'string' || !message.trim()) violations.push('message 应为非空字符串')
  else {
    if (expect.scopeBoundary) {
      if (!expect.scopeBoundary.messageIncludes.some(part => message.includes(part)))
        violations.push(`message 应包含 ${expect.scopeBoundary.messageIncludes.map(part => JSON.stringify(part)).join(' 或 ')}，实际为 ${JSON.stringify(message)}`)
    } else if (expect.messageIncludes !== undefined && !message.includes(expect.messageIncludes))
      violations.push(`message 应包含 ${JSON.stringify(expect.messageIncludes)}，实际为 ${JSON.stringify(message)}`)
    if (expect.messagePattern !== undefined) {
      let pattern: RegExp
      try {
        pattern = new RegExp(expect.messagePattern, 'u')
      } catch {
        violations.push(`用例 messagePattern 不是合法正则：${expect.messagePattern}`)
        pattern = /$^/
      }
      if (!pattern.test(message))
        violations.push(`message 不匹配 /${expect.messagePattern}/u，实际为 ${JSON.stringify(message)}`)
    }
  }

  const rawContext = body.context
  const contextIsObject = rawContext !== null && rawContext !== undefined && typeof rawContext === 'object' && !Array.isArray(rawContext)
  const responseContext = contextIsObject ? rawContext as ResponseContext : null

  if (expect.contextEmpty === true) {
    if (rawContext !== null) violations.push(`context 应为 null，实际为 ${JSON.stringify(rawContext)}`)
  } else if (expect.kind !== 'RESET') {
    if (!contextIsObject) violations.push(`context 应为对象，实际为 ${JSON.stringify(rawContext)}`)
  }
  if (expect.kind === 'RESET' && rawContext !== null) violations.push(`RESET 的 context 应为 null，实际为 ${JSON.stringify(rawContext)}`)

  if (expect.scopeBoundary) {
    const boundary = expect.scopeBoundary
    if (typeof body.field !== 'string' || !boundary.fields.includes(body.field as 'EXAM' | 'TYPE'))
      violations.push(`范围边界 field 应为 ${boundary.fields.join('/')}，实际 ${JSON.stringify(body.field)}`)
    else {
      const expectedOptions = boundary.options[body.field as 'EXAM' | 'TYPE'] ?? []
      const options = body.options
      if (!Array.isArray(options)) violations.push('CLARIFY 缺少 options 数组')
      else {
        const labels = options.map(option => option && typeof option === 'object' && typeof option.name === 'string' ? option.name : '')
        if (!sameArray(expectedOptions, labels))
          violations.push(`范围边界 ${body.field} 的 options 期望 ${JSON.stringify(expectedOptions)}，实际 ${JSON.stringify(labels)}`)
        if (body.field === 'EXAM' && labels.some(label => /ielts|雅思/i.test(label)))
          violations.push(`范围边界选项不应包含范围外考试：${JSON.stringify(labels)}`)
      }
      if (contextIsObject && responseContext?.pending !== body.field)
        violations.push(`context.pending 应与 field 一致（${JSON.stringify(body.field)}），实际 ${JSON.stringify(responseContext?.pending)}`)
    }
  } else if (expect.pending !== undefined) {
    if (!contextIsObject) violations.push(`context.pending 期望 ${JSON.stringify(expect.pending)}，但 context 不存在`)
    else if (responseContext?.pending !== expect.pending)
      violations.push(`context.pending 期望 ${JSON.stringify(expect.pending)}，实际 ${JSON.stringify(responseContext?.pending)}`)
  }
  if (expect.contextQuery !== undefined) {
    if (!contextIsObject) violations.push('context.query 无法核对：context 不存在')
    else violations.push(...compareSpec(expect.contextQuery, responseContext?.query, 'context.query', context).violations)
  }

  if (expect.kind === 'CLARIFY' && !expect.scopeBoundary) {
    if (!expect.clarify) {
      violations.push('用例错误：CLARIFY 缺少 clarify 期望')
      return violations
    }
    const clarify: ClarifySpec = expect.clarify
    if (body.field !== clarify.field) violations.push(`field 期望 ${clarify.field}，实际 ${JSON.stringify(body.field)}`)
    if (contextIsObject && responseContext?.pending !== clarify.field)
      violations.push(`待澄清项与 field 不一致：field=${clarify.field}，context.pending=${JSON.stringify(responseContext?.pending)}`)
    const options = body.options
    if (!Array.isArray(options)) violations.push('CLARIFY 缺少 options 数组')
    else {
      const labels: string[] = []
      for (const option of options) {
        if (option === null || typeof option !== 'object' || typeof option.name !== 'string') {
          violations.push(`options 含无效项：${JSON.stringify(option)}`)
          labels.push('')
        } else labels.push(option.name)
      }
      if (clarify.options !== undefined) {
        if (!sameArray(clarify.options, labels))
          violations.push(`options 期望 ${JSON.stringify(clarify.options)}，实际 ${JSON.stringify(labels)}`)
      } else if (clarify.optionPrefixes !== undefined) {
        const prefixes = clarify.optionPrefixes
        if (clarify.optionCount !== undefined && labels.length !== clarify.optionCount)
          violations.push(`options 数量期望 ${clarify.optionCount}，实际 ${labels.length}：${JSON.stringify(labels)}`)
        for (const [index, prefix] of prefixes.entries()) {
          const label = labels[index]
          if (label === undefined) {
            violations.push(`缺少第 ${index + 1} 个选项（前缀 ${JSON.stringify(prefix)}）：${JSON.stringify(labels)}`)
            continue
          }
          if (!(label === prefix || label.startsWith(prefix + ' #')))
            violations.push(`第 ${index + 1} 个选项应以 ${JSON.stringify(prefix)} 开头并带 #ID，实际 ${JSON.stringify(label)}`)
        }
        if (clarify.optionCount !== undefined && clarify.optionCount !== prefixes.length)
          violations.push('用例错误：optionCount 应等于 optionPrefixes 数量')
      } else {
        violations.push('用例错误：CLARIFY 缺少 options 或 optionPrefixes')
      }
    }
  }

  if (expect.kind === 'EXAMS' || expect.kind === 'CENTERS' || expect.kind === 'EMPTY') {
    if (!expect.query) violations.push(`用例错误：${expect.kind} 缺少 query 期望`)
    else {
      const compared = compareSpec(expect.query, body.query, 'query', context)
      violations.push(...compared.violations)
      if (contextIsObject && compared.actual) {
        const contextQuery = normalizeQuery(responseContext?.query, 'context.query')
        if (contextQuery.query) {
          const drift = compareQuery(compared.actual, contextQuery.query, 'context.query')
          if (drift.length) violations.push(`context.query 与响应 query 不一致：${drift.join('；')}`)
        } else violations.push(...contextQuery.violations)
      }
    }
    if (expect.kind === 'EXAMS') {
      if (typeof body.total !== 'number' || !Number.isInteger(body.total) || body.total < 0)
        violations.push(`total 应为非负整数，实际 ${JSON.stringify(body.total)}`)
      if (expect.total !== undefined && body.total !== expect.total)
        violations.push(`total 期望 ${expect.total}，实际 ${JSON.stringify(body.total)}`)
      if (body.page !== 1) violations.push(`page 期望 1，实际 ${JSON.stringify(body.page)}`)
      if (body.size !== 10) violations.push(`size 期望 10，实际 ${JSON.stringify(body.size)}`)
      if (!Array.isArray(body.items)) violations.push('EXAMS 缺少 items 数组')
      else if (typeof body.total === 'number' && body.total > 0 && body.items.length !== Math.min(body.total, 10))
        violations.push(`items 数量期望 ${Math.min(body.total, 10)}，实际 ${body.items.length}`)
      if (typeof body.total === 'number' && body.total === 0)
        violations.push('EXAMS 的 total 不应为 0（应返回 CENTERS 或 EMPTY）')
    }
    if (expect.kind === 'CENTERS') {
      const items = body.items
      if (!Array.isArray(items)) violations.push('CENTERS 缺少 items 数组')
      else {
        const centers = items as ResponseCenter[]
        for (const [index, item] of centers.entries()) {
          const label = `items[${index}]`
          if (item === null || typeof item !== 'object') {
            violations.push(`${label} 不是对象`)
            continue
          }
          for (const key of ['centerId', 'cityId', 'countryId'] as const) {
            if (typeof item[key] !== 'number') violations.push(`${label}.${key} 应为数字`)
          }
          for (const key of ['name', 'cityName', 'countryName'] as const) {
            if (typeof item[key] !== 'string' || !item[key]?.trim()) violations.push(`${label}.${key} 应为非空字符串`)
          }
          if (!['HAS_MATCHING_SESSIONS', 'NO_SESSIONS_IN_RANGE', 'NO_CURRENT_SESSIONS'].includes(item.sessionAvailability ?? ''))
            violations.push(`${label}.sessionAvailability 无效：${JSON.stringify(item.sessionAvailability)}`)
          const evidence = item.evidence
          if (!evidence || typeof evidence !== 'object') {
            violations.push(`${label}.evidence 缺失`)
            continue
          }
          if (item.sessionAvailability === 'NO_CURRENT_SESSIONS') {
            if (evidence.sessionId !== null && evidence.sessionId !== undefined)
              violations.push(`${label} 为 NO_CURRENT_SESSIONS，evidence.sessionId 应为 null`)
            if (typeof evidence.sourceUrl !== 'string' || !evidence.sourceUrl.trim())
              violations.push(`${label} 为 NO_CURRENT_SESSIONS，必须有关联依据 sourceUrl`)
          } else if (typeof evidence.sessionId !== 'number')
            violations.push(`${label} 为 ${item.sessionAvailability}，evidence.sessionId 应为数字`)
          if (evidence.sourceUrl !== null && evidence.sourceUrl !== undefined && typeof evidence.sourceUrl !== 'string')
            violations.push(`${label}.evidence.sourceUrl 应为字符串或 null`)
          if (evidence.verifiedAt !== null && evidence.verifiedAt !== undefined && typeof evidence.verifiedAt !== 'string')
            violations.push(`${label}.evidence.verifiedAt 应为字符串或 null`)
        }
        if (expect.centers) {
          if (centers.length !== expect.centers.length)
            violations.push(`考点数量期望 ${expect.centers.length}，实际 ${centers.length}：${JSON.stringify(centers.map(c => c?.name))}`)
          for (const [index, wanted] of expect.centers.entries()) {
            const item = centers[index]
            if (!item) continue
            const label = `items[${index}]（${wanted.name}）`
            if (item.name !== wanted.name) violations.push(`${label}.name 实际 ${JSON.stringify(item.name)}`)
            if (item.sessionAvailability !== wanted.status)
              violations.push(`${label}.sessionAvailability 期望 ${wanted.status}，实际 ${JSON.stringify(item.sessionAvailability)}`)
            if (wanted.officialUrl !== undefined && item.officialUrl !== wanted.officialUrl)
              violations.push(`${label}.officialUrl 期望 ${wanted.officialUrl}，实际 ${JSON.stringify(item.officialUrl)}`)
            const evidence = item.evidence
            if (!evidence) continue
            if (wanted.evidence === 'session' && typeof evidence.sessionId !== 'number')
              violations.push(`${label}.evidence 期望公开场次 sessionId，实际 ${JSON.stringify(evidence)}`)
            if (wanted.evidence === 'association') {
              if (evidence.sessionId !== null && evidence.sessionId !== undefined)
                violations.push(`${label}.evidence 期望关联依据（sessionId 为 null），实际 sessionId=${JSON.stringify(evidence.sessionId)}`)
              if (typeof evidence.verifiedAt !== 'string' || !evidence.verifiedAt.trim())
                violations.push(`${label}.evidence 期望关联依据，缺少 verifiedAt`)
            }
            if (wanted.sourceUrl !== undefined && evidence.sourceUrl !== wanted.sourceUrl)
              violations.push(`${label}.evidence.sourceUrl 期望 ${wanted.sourceUrl}，实际 ${JSON.stringify(evidence.sourceUrl)}`)
          }
        }
      }
    }
    if (expect.kind === 'EMPTY') {
      if (body.items !== undefined && body.items !== null) violations.push('EMPTY 不应带 items')
      if (expect.suggestion !== undefined && body.suggestion !== expect.suggestion)
        violations.push(`suggestion 期望 ${JSON.stringify(expect.suggestion)}，实际 ${JSON.stringify(body.suggestion)}`)
    }
  }

  if (expect.kind === 'OUT_OF_SCOPE') {
    if (body.query !== undefined && body.query !== null) violations.push('OUT_OF_SCOPE 不应带顶层 query')
    if (expect.messageIncludes === undefined) violations.push('用例错误：OUT_OF_SCOPE 应写明 messageIncludes')
  }

  if (expect.kind === 'RESET') {
    if (body.query !== undefined && body.query !== null) violations.push('RESET 不应带顶层 query')
  }

  if (expect.kind === 'CHAT') {
    if (body.query !== undefined && body.query !== null) violations.push('CHAT 不应带顶层 query')
  }

  return violations
}

// ───────────────────────── 汇总与绩效判定 ─────────────────────────

export type Outcome = 'passed' | 'failed' | 'blocked' | 'skipped'

export interface TurnSummary {
  step: number
  outcome: Outcome
  /** 从提交到页面显示本轮结果的耗时（毫秒）；失败/阻塞时记录到失败提示出现。 */
  ms: number | null
  apiMs?: number | null
  status: number | null
  code?: string | null
  /** 执行器说明：阻塞原因、失败摘要或跳过原因。 */
  reason?: string
  /** 执行器标记本次实际运行的第一轮（独立预热/冷启动轮）；仅此轮作为首轮单列，不进入预热统计。 */
  firstTurn?: boolean
}

export interface CaseOutcome {
  id: string
  locale: 'zh-CN' | 'en'
  tags?: readonly string[]
  status: 'passed' | 'failed' | 'blocked'
  turns: TurnSummary[]
  /** 阻塞或失败摘要（展示与记录用）。 */
  reason?: string
}

export interface Summary {
  cases: number
  /** 是否已执行完所有预期用例（被中断时为 false）。 */
  complete: boolean
  passed: number
  failed: number
  blocked: number
  zh: { passed: number; total: number }
  en: { passed: number; total: number }
  required: { passed: number; total: number; failedIds: string[]; blockedIds: string[] }
  date: { passed: number; total: number; failedIds: string[]; blockedIds: string[] }
  failedIds: string[]
  blockedIds: string[]
  turns: { executed: number; passed: number; failed: number; blocked: number; skipped: number }
  firstTurn: { caseId: string; step: number; ms: number | null; outcome: Outcome; status: number | null; code: string | null } | null
  warm: {
    samples: number
    p95Ms: number | null
    within3s: number
    within3sRatio: number | null
    sufficient: boolean
  }
  passTargetMet: boolean
  perfTargetMet: boolean
  accepted: boolean
  unmet: string[]
}

export function percentile95(values: number[]): number | null {
  if (!values.length) return null
  const sorted = [...values].sort((a, b) => a - b)
  const index = Math.max(0, Math.ceil(0.95 * sorted.length) - 1)
  return sorted[index] ?? null
}

export function summarize(outcomes: CaseOutcome[], expectedCases = outcomes.length): Summary {
  const passed = outcomes.filter(item => item.status === 'passed')
  const complete = outcomes.length === expectedCases
  const failedIds = outcomes.filter(item => item.status === 'failed').map(item => item.id)
  const blockedIds = outcomes.filter(item => item.status === 'blocked').map(item => item.id)
  const zh = outcomes.filter(item => item.locale === 'zh-CN')
  const en = outcomes.filter(item => item.locale === 'en')
  const tag = (name: string) => outcomes.filter(item => (item.tags ?? []).includes(name))
  const tagPassed = (name: string) => tag(name).filter(item => item.status === 'passed')
  const tagFailed = (name: string) => tag(name).filter(item => item.status === 'failed').map(item => item.id)
  const tagBlocked = (name: string) => tag(name).filter(item => item.status === 'blocked').map(item => item.id)

  const turns = outcomes.flatMap(item => item.turns)
  const first = turns.find(turn => turn.firstTurn === true) ?? null
  // 预热后的性能统计纳入失败轮次（超时或慢响应同样计入），排除首轮、阻塞轮与跳过步骤。
  const warmTurns = turns.filter(turn => turn.firstTurn !== true
    && turn.outcome !== 'skipped' && turn.outcome !== 'blocked' && turn.ms !== null)
  const warmValues = warmTurns.map(turn => turn.ms as number)
  const p95 = percentile95(warmValues)
  const within3s = warmValues.filter(value => value <= TARGET_WITHIN_MS).length
  const ratio = warmValues.length ? within3s / warmValues.length : null
  const sufficient = warmValues.length >= MIN_PERF_SAMPLES
  const perfTargetMet = sufficient && p95 !== null && p95 <= TARGET_WITHIN_MS && (ratio ?? 0) >= TARGET_WITHIN_RATIO

  const required = tag('required'), date = tag('date')
  const passTargetMet = passed.length >= TARGET_PASSED_CASES
    && required.length > 0 && tagPassed('required').length === required.length
    && date.length > 0 && tagPassed('date').length === date.length
  const unmet: string[] = []
  if (!complete) unmet.push(`仅执行 ${outcomes.length}/${expectedCases} 条用例，执行被中断`)
  if (passed.length < TARGET_PASSED_CASES) unmet.push(`通过用例数 ${passed.length} < ${TARGET_PASSED_CASES}`)
  for (const [name, label] of [['required', '必问用例'], ['date', '日期用例']] as const) {
    const failed = tagFailed(name), blocked = tagBlocked(name)
    if (failed.length || blocked.length)
      unmet.push(`${label}未全部通过（失败 ${failed.join(',') || '无'}；阻塞 ${blocked.join(',') || '无'}）`)
  }
  if (!sufficient) unmet.push(`预热后成功样本 ${warmValues.length} < ${MIN_PERF_SAMPLES}，性能未判定`)
  else {
    if (p95 === null || p95 > TARGET_WITHIN_MS) unmet.push(`预热后 P95 ${p95 === null ? '无' : Math.round(p95) + 'ms'} > ${TARGET_WITHIN_MS}ms`)
    if ((ratio ?? 0) < TARGET_WITHIN_RATIO) unmet.push(`3 秒内占比 ${((ratio ?? 0) * 100).toFixed(1)}% < 95%`)
  }

  return {
    cases: outcomes.length,
    complete,
    passed: passed.length,
    failed: failedIds.length,
    blocked: blockedIds.length,
    zh: { passed: zh.filter(item => item.status === 'passed').length, total: zh.length },
    en: { passed: en.filter(item => item.status === 'passed').length, total: en.length },
    required: {
      passed: tagPassed('required').length, total: required.length,
      failedIds: tagFailed('required'), blockedIds: tagBlocked('required'),
    },
    date: {
      passed: tagPassed('date').length, total: date.length,
      failedIds: tagFailed('date'), blockedIds: tagBlocked('date'),
    },
    failedIds,
    blockedIds,
    turns: {
      executed: turns.filter(turn => turn.outcome !== 'skipped').length,
      passed: turns.filter(turn => turn.outcome === 'passed').length,
      failed: turns.filter(turn => turn.outcome === 'failed').length,
      blocked: turns.filter(turn => turn.outcome === 'blocked').length,
      skipped: turns.filter(turn => turn.outcome === 'skipped').length,
    },
    firstTurn: first ? {
      caseId: outcomes.find(item => item.turns.includes(first))?.id ?? 'warmup',
      step: first.step, ms: first.ms, outcome: first.outcome, status: first.status, code: first.code ?? null,
    } : null,
    warm: { samples: warmValues.length, p95Ms: p95, within3s, within3sRatio: ratio, sufficient },
    passTargetMet,
    perfTargetMet,
    accepted: complete && passTargetMet && perfTargetMet,
    unmet,
  }
}

// ───────────────────────── 用例静态校验 ─────────────────────────

function validRange(range: RangeSpec | undefined, label: string, issues: string[]) {
  if (range === undefined) return
  if (typeof range === 'string') {
    if (!['TODAY', 'NEXT_WEEK', 'NEXT_MONTH'].includes(range)) issues.push(`${label}: 无效相对日期 ${range}`)
    return
  }
  for (const value of [range.from, range.to]) {
    try { parseDate(value) } catch { issues.push(`${label}: 无效日期 ${value}`) }
  }
  if (range.from > range.to) issues.push(`${label}: 起始日期晚于结束日期`)
}

function validateQuerySpec(spec: QuerySpec | undefined, label: string, issues: string[]) {
  if (!spec) return
  if (spec.city && !spec.city.name) issues.push(`${label}: city.name 为空`)
  if (spec.city?.country && !spec.country) issues.push(`${label}: city.country 已给出但缺少顶层 country`)
  if (spec.city?.country && spec.country && spec.city.country !== spec.country)
    issues.push(`${label}: city.country 与顶层 country 不一致`)
  validRange(spec.examDates, `${label}.examDates`, issues)
  validRange(spec.registrationDates, `${label}.registrationDates`, issues)
}

/** 返回固定 40 条用例的静态定义问题；应为空数组。 */
export function validateCaseDefinitions(): string[] {
  const issues: string[] = []
  if (cases.length !== 40) issues.push(`用例总数应为 40，实际 ${cases.length}`)
  if (zhCases.length !== 20) issues.push(`中文用例应为 20，实际 ${zhCases.length}`)
  if (enCases.length !== 20) issues.push(`英文用例应为 20，实际 ${enCases.length}`)
  const ids = new Set<string>()
  const covered = new Set<Category>()
  for (const item of cases) {
    if (ids.has(item.id)) issues.push(`重复用例编号 ${item.id}`)
    ids.add(item.id)
    const localePrefix = item.locale === 'zh-CN' ? 'zh-' : 'en-'
    if (!new RegExp(`^${localePrefix}(?:0[1-9]|1[0-9]|20)$`).test(item.id))
      issues.push(`${item.id}: 编号应属于 ${localePrefix}01–${localePrefix}20`)
    if (!item.title.trim()) issues.push(`${item.id}: 标题为空`)
    if (!item.steps.length) issues.push(`${item.id}: 没有步骤`)
    if (!item.categories.length) issues.push(`${item.id}: 没有分类`)
    for (const category of item.categories) {
      if (!ALL_CATEGORIES.includes(category)) issues.push(`${item.id}: 未知分类 ${category}`)
      covered.add(category)
    }
    for (const tag of item.tags ?? []) {
      if (tag !== 'required' && tag !== 'date') issues.push(`${item.id}: 未知标签 ${tag}`)
    }
    item.steps.forEach((step, index) => {
      const label = `${item.id} 第 ${index + 1} 步`
      const expect = step.expect
      const validKinds: Expectation['kind'][] = ['CLARIFY', 'EXAMS', 'CENTERS', 'EMPTY', 'OUT_OF_SCOPE', 'RESET', 'CHAT']
      if (!validKinds.includes(expect.kind)) issues.push(`${label}: 无效 kind ${String(expect.kind)}`)
      if ('say' in step) {
        if (!step.say.trim()) issues.push(`${label}: say 为空`)
        if (index === 0 && !('say' in step)) issues.push(`${label}: 首步必须提问`)
      } else {
        if (!step.click.trim()) issues.push(`${label}: click 为空`)
        if (index === 0) issues.push(`${label}: 首步不能点击选项`)
        const previous = item.steps[index - 1]?.expect
        if (previous?.kind !== 'CLARIFY') issues.push(`${label}: 点击前一步应为 CLARIFY`)
        else if (previous.clarify?.options && !previous.clarify.options.includes(step.click))
          issues.push(`${label}: 点击项 ${step.click} 不在上一步 options 中`)
        else if (previous.clarify?.optionPrefixes
          && !previous.clarify.optionPrefixes.some(prefix => step.click === prefix || step.click.startsWith(prefix + ' #')))
          issues.push(`${label}: 点击项 ${step.click} 不匹配上一步 optionPrefixes`)
      }
      if (expect.contextEmpty === true && expect.contextQuery !== undefined)
        issues.push(`${label}: 不能同时要求 contextEmpty 与 contextQuery`)
      if (expect.query !== undefined) validateQuerySpec(expect.query, `${label}.query`, issues)
      if (expect.contextQuery !== undefined) validateQuerySpec(expect.contextQuery, `${label}.contextQuery`, issues)
      if (expect.messagePattern !== undefined) {
        try { new RegExp(expect.messagePattern, 'u') } catch { issues.push(`${label}: messagePattern 非法`) }
      }
      if (expect.kind === 'CLARIFY' && expect.scopeBoundary) {
        const boundary = expect.scopeBoundary
        if (!boundary.fields.length || boundary.fields.some(field => field !== 'EXAM' && field !== 'TYPE'))
          issues.push(`${label}: scopeBoundary.fields 应为 EXAM/TYPE 的非空列表`)
        if (!boundary.messageIncludes.length || boundary.messageIncludes.some(text => !text.trim()))
          issues.push(`${label}: scopeBoundary.messageIncludes 不能为空`)
        for (const field of Object.keys(boundary.options)) {
          if (field !== 'EXAM' && field !== 'TYPE') issues.push(`${label}: scopeBoundary.options 含未知字段 ${field}`)
          if (!boundary.fields.includes(field as 'EXAM' | 'TYPE'))
            issues.push(`${label}: scopeBoundary.options.${field} 未在 fields 中声明`)
        }
        if (expect.query !== undefined || expect.clarify?.options === undefined)
          issues.push(`${label}: 范围边界用例应保留 query 为空的澄清期望且不返回 query`)
        if (expect.contextQuery === undefined) issues.push(`${label}: CLARIFY 应写明 contextQuery`)
      } else if (expect.kind === 'CLARIFY') {
        if (!expect.clarify) issues.push(`${label}: 缺少 clarify`)
        else {
          if (!expect.clarify.options && !expect.clarify.optionPrefixes) issues.push(`${label}: clarify 缺少选项期望`)
          if (expect.clarify.options && expect.clarify.optionPrefixes)
            issues.push(`${label}: clarify 不能同时使用 options 与 optionPrefixes`)
          if (expect.clarify.optionPrefixes
            && expect.clarify.optionCount !== expect.clarify.optionPrefixes.length)
            issues.push(`${label}: optionCount 应等于 optionPrefixes 数量`)
          if (expect.clarify.optionCount !== undefined && expect.clarify.options
            && expect.clarify.optionCount !== expect.clarify.options.length)
            issues.push(`${label}: optionCount 应等于 options 数量`)
        }
        if (expect.pending === undefined) issues.push(`${label}: CLARIFY 应写明 pending`)
        if (expect.contextQuery === undefined) issues.push(`${label}: CLARIFY 应写明 contextQuery`)
        if (expect.query !== undefined) issues.push(`${label}: CLARIFY 不应写 query`)
      }
      if (expect.kind === 'CLARIFY' && expect.scopeBoundary && expect.pending === undefined)
        issues.push(`${label}: CLARIFY 应写明 pending`)
      if (expect.kind === 'EXAMS') {
        if (expect.query === undefined) issues.push(`${label}: EXAMS 应写明 query`)
        if (expect.total === undefined || !Number.isInteger(expect.total) || expect.total < 1)
          issues.push(`${label}: EXAMS 应写明正数 total`)
        if (expect.contextEmpty === true) issues.push(`${label}: EXAMS 不应 contextEmpty`)
        if (expect.clarify || expect.centers || expect.suggestion !== undefined)
          issues.push(`${label}: EXAMS 含不适用字段`)
      }
      if (expect.kind === 'CENTERS') {
        if (expect.query === undefined) issues.push(`${label}: CENTERS 应写明 query`)
        if (!expect.centers?.length) issues.push(`${label}: CENTERS 应写明 centers`)
        for (const [i, center] of (expect.centers ?? []).entries()) {
          if (!center.evidence) issues.push(`${label}: centers[${i}] 应写明 evidence`)
          if (center.evidence === 'association' && !center.sourceUrl)
            issues.push(`${label}: centers[${i}] 的关联依据应写明 sourceUrl`)
          if (center.status === 'NO_CURRENT_SESSIONS' && center.evidence !== 'association')
            issues.push(`${label}: centers[${i}] 无当前场次时应为关联依据`)
          if (center.status !== 'NO_CURRENT_SESSIONS' && center.evidence !== 'session')
            issues.push(`${label}: centers[${i}] 有当前场次时应为场次依据`)
        }
        if (expect.total !== undefined || expect.suggestion !== undefined || expect.clarify)
          issues.push(`${label}: CENTERS 含不适用字段`)
      }
      if (expect.kind === 'EMPTY') {
        if (expect.query === undefined) issues.push(`${label}: EMPTY 应写明 query`)
        if (expect.suggestion === undefined) issues.push(`${label}: EMPTY 应写明 suggestion`)
        if (expect.messageIncludes === undefined) issues.push(`${label}: EMPTY 应写明 messageIncludes`)
        if (expect.clarify || expect.centers || expect.total !== undefined) issues.push(`${label}: EMPTY 含不适用字段`)
      }
      if (expect.kind === 'OUT_OF_SCOPE') {
        if (expect.contextQuery === undefined) issues.push(`${label}: OUT_OF_SCOPE 应写明 contextQuery 以核对保留条件`)
        if (expect.messageIncludes === undefined) issues.push(`${label}: OUT_OF_SCOPE 应写明 messageIncludes`)
        if (expect.query !== undefined || expect.clarify || expect.total !== undefined || expect.centers)
          issues.push(`${label}: OUT_OF_SCOPE 含不适用字段`)
      }
      if (expect.kind === 'RESET') {
        if (expect.contextEmpty !== true) issues.push(`${label}: RESET 应要求 contextEmpty`)
        if (expect.messageIncludes === undefined) issues.push(`${label}: RESET 应写明 messageIncludes`)
        if (expect.query !== undefined || expect.clarify || expect.contextQuery !== undefined)
          issues.push(`${label}: RESET 含不适用字段`)
      }
      if (expect.kind === 'CHAT') {
        if (expect.contextEmpty !== true && expect.contextQuery === undefined)
          issues.push(`${label}: CHAT 应写明 contextQuery 或 contextEmpty`)
        if (expect.query !== undefined || expect.clarify || expect.centers || expect.total !== undefined)
          issues.push(`${label}: CHAT 含不适用字段`)
      }
    })
  }
  for (const category of ALL_CATEGORIES) {
    if (!covered.has(category)) issues.push(`缺少覆盖分类 ${category}`)
  }
  const required = cases.filter(item => item.tags?.includes('required'))
  const date = cases.filter(item => item.tags?.includes('date'))
  if (required.length !== 9) issues.push(`必问用例应为 9 条，实际 ${required.length}`)
  if (date.length !== 13) issues.push(`日期用例应为 13 条，实际 ${date.length}`)
  for (const id of ['zh-03', 'en-03']) {
    const item = cases.find(entry => entry.id === id)
    if (!item?.tags?.includes('required')) issues.push(`${id}: 范围边界用例应标为 required`)
  }
  return issues
}

export type { AcceptanceCase }
