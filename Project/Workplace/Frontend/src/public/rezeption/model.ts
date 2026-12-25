import { queryString, type Filters, type Query } from '../filters/query.ts'
import type { Directory } from '../filters/directory.ts'
import type { SessionCard } from '../exams/model.ts'

/** 对话接口的查询快照：沿用公开场次接口的字段名，固定 size=10、CURRENT、EXAM_ASC。 */
export interface TurnQuery {
  languageIds?: string[]
  brandIds?: string[]
  typeIds?: string[]
  levelIds?: string[]
  countryIds?: string[]
  cityIds?: string[]
  centerIds?: string[]
  statuses?: string[]
  examFrom?: string | null
  examTo?: string | null
  registrationFrom?: string | null
  registrationTo?: string | null
  scope?: 'CURRENT'
  sort?: 'EXAM_ASC'
  page?: number
  size?: number
}

export interface TurnOption {
  id: number
  name: string
}

export interface TurnContext {
  query?: TurnQuery | null
  goal?: 'EXAMS' | 'CENTERS'
  pending?: string | null
  unresolved?: 'EXAM' | 'REGISTRATION' | null
  missingPlace?: string | null
}

export interface Evidence {
  sessionId: number | null
  sourceUrl: string | null
  verifiedAt: string | null
}

export type SessionAvailability = 'HAS_MATCHING_SESSIONS' | 'NO_SESSIONS_IN_RANGE' | 'NO_CURRENT_SESSIONS'

export interface CenterItem {
  centerId: number
  name: string
  cityId: number
  cityName: string
  countryId: number
  countryName: string
  officialUrl: string | null
  sessionAvailability: SessionAvailability
  evidence: Evidence
}

export type TurnKind = 'CHAT' | 'CLARIFY' | 'EXAMS' | 'CENTERS' | 'EMPTY' | 'OUT_OF_SCOPE' | 'RESET'

export interface TurnResponse {
  kind: TurnKind
  message: string
  context: TurnContext | null
  field?: 'EXAM' | 'TYPE' | 'LEVEL' | 'PLACE' | 'CITY' | 'CENTER' | 'DATE'
  options?: TurnOption[]
  query?: TurnQuery
  total?: number
  page?: number
  size?: number
  items?: SessionCard[] | CenterItem[]
  suggestion?: string
}

export interface RezeptionRequest {
  previousChat?: { question: string; answer: string }
  message: string
  uiLocale: 'zh-CN' | 'en'
  timeZone: string
  context: TurnContext | null
}

export const TURN_PAGE_SIZE = 10
export const FIRST_VISIBLE = 5
/** 前后端统一 10 秒超时：后端推理预算 8 秒，留出传输余量。 */
export const TURN_TIMEOUT_MS = 10_000

/** 从查询快照生成公开场次接口参数；未选维度不出现在参数中。 */
export function turnQueryParams(query: TurnQuery | null | undefined, page?: number): URLSearchParams {
  const filters: Filters = {
    languageIds: query?.languageIds ?? [],
    brandIds: query?.brandIds ?? [],
    typeIds: query?.typeIds ?? [],
    levelIds: query?.levelIds ?? [],
    countryIds: query?.countryIds ?? [],
    cityIds: query?.cityIds ?? [],
    centerIds: query?.centerIds ?? [],
    statuses: query?.statuses ?? [],
    examFrom: query?.examFrom ?? '',
    examTo: query?.examTo ?? '',
    registrationFrom: query?.registrationFrom ?? '',
    registrationTo: query?.registrationTo ?? '',
  }
  const full: Query = {
    filters,
    scope: 'CURRENT',
    sort: 'EXAM_ASC',
    page: page ?? query?.page ?? 1,
    size: 10,
  }
  return new URLSearchParams(queryString(full))
}

/** 「使用筛选查询」的 URL：只带已确认条件，分页/排序交给筛选页默认值。 */
export function filterHref(query: TurnQuery | null | undefined): string {
  if (!query) return '/'
  const params = turnQueryParams(query, 1)
  params.delete('scope')
  params.delete('sort')
  params.delete('page')
  params.delete('size')
  const search = params.toString()
  return search ? '/?' + search : '/'
}

/**
 * 考点「查看场次」的 URL：固定到该考点及其城市/国家。
 * 所选日期无场次但其他日期有场次时，去掉日期条件以查看现有场次。
 */
export function centerSessionsHref(
  query: TurnQuery | null | undefined,
  item: Pick<CenterItem, 'centerId' | 'cityId' | 'countryId'>,
  options: { keepDates?: boolean } = {},
): string {
  const params = turnQueryParams(query, 1)
  params.set('centerIds', String(item.centerId))
  params.set('cityIds', String(item.cityId))
  params.set('countryIds', String(item.countryId))
  if (options.keepDates === false) {
    params.delete('examFrom')
    params.delete('examTo')
    params.delete('registrationFrom')
    params.delete('registrationTo')
  }
  params.delete('scope')
  params.delete('sort')
  params.delete('page')
  params.delete('size')
  return '/?' + params.toString()
}

/** 按场次 ID 去重，保留先出现的顺序。 */
export function dedupeCards(existing: SessionCard[], incoming: SessionCard[]): SessionCard[] {
  const seen = new Set(existing.map(card => card.exam.id))
  const merged = [...existing]
  for (const card of incoming) {
    if (seen.has(card.exam.id)) continue
    seen.add(card.exam.id)
    merged.push(card)
  }
  return merged
}

/** 首批只展示 5 张，同页其余结果留作“加载更多”的缓存。 */
export function initialCards(response: TurnResponse): { visible: SessionCard[]; rest: SessionCard[] } {
  const items = (response.items ?? []) as SessionCard[]
  return { visible: items.slice(0, FIRST_VISIBLE), rest: items.slice(FIRST_VISIBLE) }
}

function nameOf(directory: Directory, dimension: keyof Directory, id: string) {
  return directory[dimension].find(option => option.id === id)?.name ?? '#' + id
}

/** 把查询快照翻译为可读的条件标签（按站点语言显示目录名称）。 */
export function describeQuery(query: TurnQuery | null | undefined, directory: Directory): string[] {
  if (!query) return []
  const parts: string[] = []
  const add = (dimension: keyof Directory, ids: string[] | undefined) => {
    if (ids?.length) parts.push(ids.map(id => nameOf(directory, dimension, id)).join(' / '))
  }
  add('typeIds', query.typeIds)
  add('brandIds', query.brandIds)
  add('levelIds', query.levelIds)
  add('languageIds', query.languageIds)
  add('countryIds', query.countryIds)
  add('cityIds', query.cityIds)
  add('centerIds', query.centerIds)
  add('statuses', query.statuses)
  if (query.examFrom || query.examTo) parts.push(`${query.examFrom || '…'} – ${query.examTo || '…'}`)
  if (query.registrationFrom || query.registrationTo) {
    parts.push(`${query.registrationFrom || '…'} – ${query.registrationTo || '…'}`)
  }
  return parts
}

export interface CenterGroup {
  cityId: number
  cityName: string
  countryName: string
  items: CenterItem[]
}

/** 考点按城市分组，保持接口返回顺序。 */
export function groupCenters(items: CenterItem[]): CenterGroup[] {
  const groups = new Map<number, CenterGroup>()
  for (const item of items) {
    let group = groups.get(item.cityId)
    if (!group) {
      group = { cityId: item.cityId, cityName: item.cityName, countryName: item.countryName, items: [] }
      groups.set(item.cityId, group)
    }
    group.items.push(item)
  }
  return [...groups.values()]
}

export interface StoredMessage {
  role: 'user' | 'assistant'
  text: string
  /** 用户消息发出时携带的上下文；重试同一轮时复用。 */
  context?: TurnContext | null
  response?: TurnResponse
  /** 已加载的考试卡片（含尚未展示的缓存项）。 */
  cards?: SessionCard[]
  /** 当前已展示的卡片数。 */
  shown?: number
  /** 下一批要请求的公开场次页码。 */
  nextPage?: number
  loadingMore?: boolean
  moreError?: string
  failed?: TurnFailure & { retryText: string }
}

const STORAGE_KEY = 'examtracker.rezeption'

/** 标签页会话存储；不可用或内容损坏时退回空会话。 */
export function loadSession(storage: Storage | undefined): StoredMessage[] {
  try {
    const raw = storage?.getItem(STORAGE_KEY)
    if (!raw) return []
    const parsed = JSON.parse(raw) as { version?: number; messages?: StoredMessage[] }
    if (parsed?.version !== 1 || !Array.isArray(parsed.messages)) return []
    const restored: StoredMessage[] = []
    let lastUserText = ''
    for (const item of parsed.messages) {
      if (!item || (item.role !== 'user' && item.role !== 'assistant')) continue
      if (item.role === 'user') {
        lastUserText = typeof item.text === 'string' ? item.text : ''
        restored.push({ role: 'user', text: lastUserText, context: item.context ?? null })
        continue
      }
      if (!item.response && !item.failed && !item.text) {
        // 上一轮请求在刷新或离开页面时被中断：保留提问并给出重试入口。
        restored.push({
          role: 'assistant', text: '',
          failed: { kind: 'unknown', status: 0, code: 'INTERRUPTED', retryText: lastUserText },
        })
        continue
      }
      restored.push({ ...item, loadingMore: false, moreError: '' })
    }
    // 会话以用户消息结尾（请求在写入助手占位前被中断）：补一个可重试的失败占位。
    if (restored.at(-1)?.role === 'user') {
      restored.push({
        role: 'assistant', text: '',
        failed: { kind: 'unknown', status: 0, code: 'INTERRUPTED', retryText: restored.at(-1)?.text ?? '' },
      })
    }
    return restored
  } catch {
    return []
  }
}

export function saveSession(storage: Storage | undefined, messages: StoredMessage[]) {
  try {
    // 空会话不写入存储：新对话后保持标签页干净，刷新也不会恢复旧消息。
    if (!messages.length) storage?.removeItem(STORAGE_KEY)
    else storage?.setItem(STORAGE_KEY, JSON.stringify({ version: 1, messages }))
  } catch {
    // 存储不可用（隐私模式、配额）时保留页面内存中的会话。
  }
}

export function clearSession(storage: Storage | undefined) {
  try {
    storage?.removeItem(STORAGE_KEY)
  } catch {
    // 忽略受限上下文中的清除失败。
  }
}

export type FailureKind = 'busy' | 'timeout' | 'invalid' | 'unavailable' | 'output' | 'network' | 'csrf' | 'cancelled' | 'unknown'

export interface TurnFailure {
  kind: FailureKind
  status: number
  code: string
  requestId?: string
}

/** 把 HTTP 状态与错误码映射为界面可读的失败类别。 */
export function classifyFailure(status: number, code = '', requestId?: string): TurnFailure {
  const base = { status, code, ...(requestId ? { requestId } : {}) }
  if (status === 429 || code === 'AI_BUSY') return { ...base, kind: 'busy', code: code || 'AI_BUSY' }
  if (status === 504 || code === 'AI_TIMEOUT') return { ...base, kind: 'timeout', code: code || 'AI_TIMEOUT' }
  if (status === 400 || code === 'INVALID_REQUEST') return { ...base, kind: 'invalid', code: code || 'INVALID_REQUEST' }
  if (status === 502 || code === 'AI_OUTPUT_INVALID') return { ...base, kind: 'output', code: code || 'AI_OUTPUT_INVALID' }
  if (status === 503) return { ...base, kind: 'unavailable', code: code || 'AI_UNAVAILABLE' }
  if (status === 403) return { ...base, kind: 'csrf', code: code || 'FORBIDDEN' }
  if (code === 'CANCELLED') return { ...base, kind: 'cancelled', code }
  if (status === 0) return { ...base, kind: 'network', code: code || 'NETWORK_ERROR' }
  return { ...base, kind: 'unknown', code: code || 'UNKNOWN_ERROR' }
}
