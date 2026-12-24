import { TURN_TIMEOUT_MS, turnQueryParams, type RezeptionRequest, type TurnQuery, type TurnResponse } from './model.ts'
import type { SessionCard } from '../exams/model.ts'

/** 对话接口或场次分页接口返回的非 2xx 错误。 */
export class TurnError extends Error {
  constructor(
    readonly status: number,
    readonly code: string,
    readonly requestId?: string,
  ) {
    super(code || 'REQUEST_FAILED')
  }
}

interface CsrfToken {
  headerName: string
  token: string
}

let csrf: CsrfToken | undefined

async function requestCsrf(): Promise<CsrfToken> {
  const response = await fetch('/api/v1/auth/csrf', {
    credentials: 'same-origin', cache: 'no-store', signal: AbortSignal.timeout(TURN_TIMEOUT_MS),
  })
  if (!response.ok) throw new TurnError(response.status, 'CSRF_UNAVAILABLE')
  csrf = await response.json() as CsrfToken
  return csrf
}

/** 匿名对话也沿用同源 CSRF：先取令牌并保留会话 Cookie。 */
export async function ensureCsrf(): Promise<CsrfToken> {
  return csrf ?? requestCsrf()
}

/** 提交一轮对话；调用方取消时抛出 AbortError，超时抛出 TimeoutError。 */
export async function postTurn(request: RezeptionRequest, signal?: AbortSignal): Promise<TurnResponse> {
  const token = await ensureCsrf()
  const response = await fetch('/api/v1/public/ai-rezeption/turns', {
    method: 'POST',
    credentials: 'same-origin',
    cache: 'no-store',
    headers: { 'Content-Type': 'application/json', [token.headerName]: token.token },
    body: JSON.stringify(request),
    signal: signal ? AbortSignal.any([signal, AbortSignal.timeout(TURN_TIMEOUT_MS)]) : AbortSignal.timeout(TURN_TIMEOUT_MS),
  })
  if (response.ok) return await response.json() as TurnResponse
  let body: { code?: string; requestId?: string } = {}
  try { body = await response.json() as { code?: string; requestId?: string } } catch { /* 框架层错误可能没有 JSON 响应体 */ }
  // 403 通常是 CSRF 令牌轮换或会话过期：丢弃本地令牌，下次重试时重新获取。
  if (response.status === 403) csrf = undefined
  throw new TurnError(response.status, body.code ?? '', body.requestId)
}

export interface ExamsPage {
  total: number
  page: number
  size: number
  items: SessionCard[]
}

/** 「加载更多」直接调用公开场次接口，沿用该结果块的查询快照与排序。 */
export async function fetchExamsPage(query: TurnQuery | null | undefined, page: number, signal?: AbortSignal): Promise<ExamsPage> {
  const params = turnQueryParams(query, page)
  const response = await fetch('/api/v1/public/exams?' + params.toString(), {
    credentials: 'omit', cache: 'no-store',
    signal: signal ? AbortSignal.any([signal, AbortSignal.timeout(15_000)]) : AbortSignal.timeout(15_000),
  })
  if (!response.ok) throw new TurnError(response.status, 'QUERY_UNAVAILABLE')
  return await response.json() as ExamsPage
}
