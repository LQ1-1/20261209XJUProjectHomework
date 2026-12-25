/**
 * AI Rezeption 固定 40 条双语用例的真实浏览器验收执行器。
 *
 * 运行条件：Vite 前端（默认 http://127.0.0.1:5173）、可访问的 Spring Boot 后端、
 * 独立验收库已执行 acceptance/seed.sql、Ollama 已加载本地 Gemma 4 模型。
 * 执行器只通过公开页面和公开接口工作，不写数据库，不修改生产范围。
 *
 * 用法：
 *   PLAYWRIGHT_CHANNEL=msedge node --experimental-strip-types acceptance/live.ts http://127.0.0.1:5173 > report.log
 *
 * 输出：逐用例、逐轮UTF-8文本记录；最后一行是 JSON 汇总，供验收记录引用。
 * 退出码：0 = 通过数与性能目标均达到；1 = 已真实执行但未达标或有失败；2 = 前置数据/环境阻塞。
 * 不使用模拟响应填充结果；模型未接通（503 AI_UNAVAILABLE）的轮次及用例标为 blocked，不计为 failed。
 */
import { chromium, type Browser, type Page } from '@playwright/test'
import { cases, type AcceptanceCase, type Expectation } from './cases.ts'
import {
  REQUEST_TIMEOUT_MS, judgeTurn, resolveRange, summarize, todayInZone, validateCaseDefinitions,
  type CaseOutcome, type JudgeContext, type ObservedTurn, type QueryDirectory, type ResponseBody, type ResponseCenter,
  type Summary, type TurnSummary,
} from './judge.ts'

const BASE = (process.argv[2] ?? 'http://127.0.0.1:5173').replace(/\/+$/, '')
const TIMEZONE = 'Asia/Shanghai'
const CHANNEL = process.env.PLAYWRIGHT_CHANNEL || 'chrome'
const PAGE_TIMEOUT_MS = 15_000
/** 浏览器对单轮对话的硬超时 10 秒；多留 2 秒等待错误提示渲染。 */
const TURN_DISPLAY_TIMEOUT_MS = REQUEST_TIMEOUT_MS + 2_000
const THINKING: Record<string, string> = { 'zh-CN': '正在思考…', en: 'Thinking…' }

interface FixtureCheck {
  name: string
  ok: boolean
  detail: string
}

interface PublicCatalog {
  brands: { id: number; name: string }[]
  types: { id: number; name: string }[]
  levels: { id: number; name: string }[]
}

interface PublicFilters {
  countries: { id: number; code: string; names: { zh: string | null; en: string } }[]
  cities: { id: number; countryId: number; names: { zh: string | null; en: string } }[]
  centers: { id: number; cityId: number; name: string }[]
}

interface CapturedTurn {
  status: number
  body: ResponseBody | null
  errorCode: string | null
  requestId: string | null
  capturedAt: number
  /** 响应体异步读取完成的信号；等待方必须 await 后再判定。 */
  ready: Promise<void>
}

class BlockedError extends Error {}

function log(line = '') { process.stdout.write(line + '\n') }

async function getJson<T>(path: string, signal?: AbortSignal): Promise<T> {
  const response = await fetch(BASE + path, { signal, credentials: 'omit', cache: 'no-store' })
  if (!response.ok) throw new Error(`GET ${path} -> HTTP ${response.status}`)
  return await response.json() as T
}

function nextWeek(today: string) {
  return resolveRange('NEXT_WEEK', today)
}

function nextMonth(today: string) {
  return resolveRange('NEXT_MONTH', today)
}

/** 核对独立库数据是否符合 seed.sql 约定；不符合时 40 条用例全部标为阻塞。 */
async function preflight(today: string): Promise<{ dir: QueryDirectory; issues: string[]; checks: FixtureCheck[] }> {
  const checks: FixtureCheck[] = []
  const issues: string[] = []
  let catalog: PublicCatalog, filters: PublicFilters
  try {
    ;[catalog, filters] = await Promise.all([
      getJson<PublicCatalog>('/api/v1/public/catalog'),
      getJson<PublicFilters>('/api/v1/public/geography/filters'),
    ])
  } catch (error) {
    const message = `无法读取公开目录或场次接口（${BASE}）：${error instanceof Error ? error.message : String(error)}`
    return {
      dir: {} as QueryDirectory, checks, issues: [message],
    }
  }

  const findType = (name: string) => catalog.types.find(item => item.name === name)?.id
  const findLevel = (name: string) => catalog.levels.find(item => item.name === name)?.id
  const findBrand = (name: string) => catalog.brands.find(item => item.name === name)?.id
  const country = (code: string) => filters.countries.find(item => item.code === code)?.id
  const city = (nameEn: string, countryCode: string) => filters.cities.find(item =>
    item.names.en === nameEn && item.countryId === country(countryCode))?.id
  const center = (name: string) => filters.centers.find(item => item.name === name)?.id

  const goethe = findType('Goethe-Zertifikat')
  const b1 = findLevel('B1'), b2 = findLevel('B2')
  const de = country('DE'), at = country('AT'), ch = country('CH'), fr = country('FR'), gb = country('GB'), ca = country('CA')
  const berlin = city('Berlin', 'DE'), munich = city('Munich', 'DE')
  const londonGb = city('London', 'GB'), londonCa = city('London', 'CA')

  const check = (name: string, ok: boolean, detail: string) => {
    checks.push({ name, ok, detail })
    if (!ok) issues.push(`${name}：${detail}`)
  }

  check('Goethe 目录', goethe !== undefined && findBrand('Goethe') !== undefined && b1 !== undefined && b2 !== undefined,
    `type=${goethe} brand=${findBrand('Goethe')} B1=${b1} B2=${b2}`)
  check('六国与城市目录', [de, at, ch, fr, gb, ca].every(id => id !== undefined)
    && [berlin, munich, londonGb, londonCa].every(id => id !== undefined),
  `countries=${[de, at, ch, fr, gb, ca].join(',')} Berlin=${berlin} Munich=${munich} LondonGB=${londonGb} LondonCA=${londonCa}`)
  const goetheCenterNames = ['Goethe-Institut Berlin', 'Goethe-Institut München', 'Goethe-Institut Wien', 'Goethe-Institut Zürich', 'Goethe-Institut London']
  check('五个考点目录', goetheCenterNames.every(name => center(name) !== undefined) && filters.centers.length === 5,
    `实际 ${filters.centers.length} 个：${filters.centers.map(item => item.name).join(' / ')}`)

  if (goethe === undefined || b1 === undefined || b2 === undefined || de === undefined || at === undefined
    || ch === undefined || fr === undefined || gb === undefined || londonGb === undefined || berlin === undefined || munich === undefined) {
    return { dir: {} as QueryDirectory, issues, checks }
  }

  const week = nextWeek(today), month = nextMonth(today)
  const exams = async (params: Record<string, string | number | undefined>) => {
    const query = new URLSearchParams()
    for (const [key, value] of Object.entries(params)) if (value !== undefined) query.set(key, String(value))
    for (const key of ['typeIds', 'levelIds', 'countryIds', 'cityIds', 'centerIds']) {
      if (!query.has(key)) query.delete(key)
    }
    query.set('scope', 'CURRENT'); query.set('sort', 'EXAM_ASC'); query.set('page', '1'); query.set('size', '10')
    return await getJson<{ total: number }>('/api/v1/public/exams?' + query.toString())
  }
  const expectTotal = async (name: string, expected: number, params: Record<string, string | number | undefined>) => {
    try {
      const result = await exams(params)
      check(name, result.total === expected, `期望 total=${expected}，实际 ${result.total}`)
    } catch (error) {
      check(name, false, error instanceof Error ? error.message : String(error))
    }
  }

  const type = goethe
  await expectTotal('德国 Goethe B1 当前场次', 12, { typeIds: type, levelIds: b1, countryIds: de })
  await expectTotal('柏林 B1', 8, { typeIds: type, levelIds: b1, countryIds: de, cityIds: berlin })
  await expectTotal('慕尼黑 B1', 4, { typeIds: type, levelIds: b1, countryIds: de, cityIds: munich })
  await expectTotal('柏林 B1 考点', 8, { typeIds: type, levelIds: b1, countryIds: de, cityIds: berlin, centerIds: center('Goethe-Institut Berlin') })
  await expectTotal('德国 B1 下周考试', 2, { typeIds: type, levelIds: b1, countryIds: de, examFrom: week.from, examTo: week.to })
  await expectTotal('柏林 B1 下周考试', 1, { typeIds: type, levelIds: b1, countryIds: de, cityIds: berlin, examFrom: week.from, examTo: week.to })
  await expectTotal('德国 B1 下月考试', 2, { typeIds: type, levelIds: b1, countryIds: de, examFrom: month.from, examTo: month.to })
  await expectTotal('柏林 B1 下月考试', 1, { typeIds: type, levelIds: b1, countryIds: de, cityIds: berlin, examFrom: month.from, examTo: month.to })
  await expectTotal('德国 B1 下月报名开放', 2, { typeIds: type, levelIds: b1, countryIds: de, registrationFrom: month.from, registrationTo: month.to })
  await expectTotal('柏林 B2 下月报名开放', 1, { typeIds: type, levelIds: b2, countryIds: de, cityIds: berlin, registrationFrom: month.from, registrationTo: month.to })
  await expectTotal('奥地利 B1', 1, { typeIds: type, levelIds: b1, countryIds: at })
  await expectTotal('英国伦敦 B1', 1, { typeIds: type, levelIds: b1, countryIds: gb, cityIds: londonGb })
  await expectTotal('法国 B1 为空', 0, { typeIds: type, levelIds: b1, countryIds: fr })
  await expectTotal('瑞士 B1 无当前场次', 0, { typeIds: type, levelIds: b1, countryIds: ch })

  // 供 judge 使用的目录 ID 解析：按国家代码限定同名城市。
  const dir: QueryDirectory = {
    type: name => catalog.types.find(item => item.name === name)?.id.toString(),
    level: name => catalog.levels.find(item => item.name === name)?.id.toString(),
    country: code => filters.countries.find(item => item.code === code)?.id.toString(),
    city: (name, countryCode) => filters.cities.find(item =>
      item.names.en === name && (!countryCode || item.countryId === country(countryCode)))?.id.toString(),
    center: name => filters.centers.find(item => item.name === name)?.id.toString(),
    centerCity: name => {
      const found = filters.centers.find(item => item.name === name)
      if (!found) return undefined
      const town = filters.cities.find(item => item.id === found.cityId)
      if (!town) return undefined
      return { name: town.names.en, country: filters.countries.find(item => item.id === town.countryId)?.code ?? '' }
    },
  }
  return { dir, issues, checks }
}

function describeExpected(expect: Expectation): string {
  const bits: string[] = [`kind=${expect.kind}`]
  if (expect.scopeBoundary) {
    bits.push(`scopeBoundary fields=${expect.scopeBoundary.fields.join('/')}`)
    for (const field of expect.scopeBoundary.fields)
      bits.push(`${field} options=${JSON.stringify(expect.scopeBoundary.options[field] ?? [])}`)
  } else if (expect.clarify) bits.push(`field=${expect.clarify.field}`, `options=${(expect.clarify.options ?? expect.clarify.optionPrefixes)?.join(' | ') ?? '[]'}`)
  if (expect.query) bits.push(`query=${JSON.stringify(expect.query)}`)
  if (expect.contextQuery) bits.push(`contextQuery=${JSON.stringify(expect.contextQuery)}`)
  if (expect.total !== undefined) bits.push(`total=${expect.total}`)
  if (expect.centers) bits.push(`centers=${expect.centers.map(item => `${item.name}(${item.status})`).join(' / ')}`)
  if (expect.pending !== undefined) bits.push(`pending=${expect.pending ?? 'null'}`)
  if (expect.suggestion !== undefined) bits.push(`suggestion=${expect.suggestion}`)
  if (expect.messageIncludes !== undefined) bits.push(`messageIncludes=${expect.messageIncludes}`)
  if (expect.messagePattern !== undefined) bits.push(`messagePattern=${expect.messagePattern}`)
  return bits.join(' ')
}

function describeActual(body: ResponseBody | null, status: number): string {
  if (!body) return `HTTP ${status}，无 JSON 响应体`
  const bits: string[] = [`HTTP ${status}`, `kind=${body.kind ?? '?'}`, `message=${JSON.stringify(body.message ?? '')}`]
  if (body.field !== undefined) bits.push(`field=${body.field}`, `options=${JSON.stringify(body.options ?? [])}`)
  if (body.total !== undefined) bits.push(`total=${body.total}`, `page=${body.page}`, `size=${body.size}`, `items=${Array.isArray(body.items) ? body.items.length : '?'}`)
  if (body.query !== undefined) bits.push(`query=${JSON.stringify(body.query)}`)
  if (body.context !== undefined) bits.push(`context=${JSON.stringify(body.context)}`)
  if (body.suggestion !== undefined) bits.push(`suggestion=${JSON.stringify(body.suggestion)}`)
  if (body.items && body.kind === 'CENTERS') {
    bits.push(`centers=${JSON.stringify((body.items as ResponseCenter[]).map(item => ({ name: item?.name, status: item?.sessionAvailability, evidence: item?.evidence })))}`)
  }
  return bits.join(' ')
}

async function openPage(browser: Browser, locale: string): Promise<Page> {
  const page = await browser.newPage({ locale, timezoneId: TIMEZONE, viewport: { width: 1280, height: 1000 } })
  page.setDefaultTimeout(PAGE_TIMEOUT_MS)
  await page.goto(BASE + '/ai-rezeption', { waitUntil: 'domcontentloaded' })
  await page.evaluate(saved => {
    try { localStorage.setItem('examtracker.locale', saved) } catch { /* ignore */ }
    try { sessionStorage.clear() } catch { /* ignore */ }
  }, locale)
  await page.reload({ waitUntil: 'domcontentloaded' })
  await page.locator('#rezeption-input').waitFor({ state: 'visible' })
  await page.waitForLoadState('networkidle').catch(() => {})
  return page
}

async function resetSession(page: Page, locale: string) {
  await page.evaluate(saved => {
    try { localStorage.setItem('examtracker.locale', saved) } catch { /* ignore */ }
    try { sessionStorage.clear() } catch { /* ignore */ }
  }, locale)
  await page.reload({ waitUntil: 'domcontentloaded' })
  await page.locator('#rezeption-input').waitFor({ state: 'visible' })
  await page.waitForLoadState('networkidle').catch(() => {})
}

function readTurnBody(raw: string): ResponseBody | null {
  try {
    const parsed = JSON.parse(raw) as unknown
    return parsed && typeof parsed === 'object' && !Array.isArray(parsed) ? parsed as ResponseBody : null
  } catch {
    return null
  }
}

/** 核对页面实际呈现的卡片、选项与链接，不只核对接口 JSON。 */
async function checkRenderedUi(page: Page, expect: Expectation, body: ResponseBody): Promise<string[]> {
  const violations: string[] = []
  const snapshot = await page.evaluate(() => {
    const turns = document.querySelectorAll('.turn.assistant')
    const last = turns[turns.length - 1]
    if (!last) return null
    const text = (node: Element | null | undefined) => (node?.textContent ?? '').replace(/\s+/g, ' ').trim()
    return {
      options: Array.from(last.querySelectorAll('.options button')).map(node => text(node)),
      cards: Array.from(last.querySelectorAll('.exam-card')).map(node => text(node)),
      centerCards: Array.from(last.querySelectorAll('.center-card')).map(node => ({
        name: text(node.querySelector('h3')),
        status: text(node.querySelector('.center-status')),
        links: Array.from(node.querySelectorAll('.center-links a')).map(link => ({
          text: text(link), href: link.getAttribute('href') ?? '',
        })),
      })),
      failed: last.querySelector('.bubble.failed') !== null,
      suggestion: text(last.querySelector('.suggest button, .suggest a')),
      filterLinks: Array.from(last.querySelectorAll('.suggest a, .result-filter a')).map(link => link.getAttribute('href') ?? ''),
      countText: text(last.querySelector('.count-line')),
    }
  })
  if (!snapshot) return ['页面缺少助手消息容器']
  if (snapshot.failed) violations.push('页面显示了失败提示')

  if (expect.kind === 'CLARIFY') {
    const options = (body.options ?? []).map(option => option?.name ?? '')
    if (snapshot.options.length !== options.length)
      violations.push(`页面选项数量期望 ${options.length}，实际 ${snapshot.options.length}：${JSON.stringify(snapshot.options)}`)
    else if (options.some((name, index) => snapshot.options[index] !== name))
      violations.push(`页面选项文本与响应不一致：页面=${JSON.stringify(snapshot.options)} 响应=${JSON.stringify(options)}`)
  }
  if (expect.kind === 'EXAMS') {
    const total = typeof body.total === 'number' ? body.total : 0
    if (snapshot.cards.length !== Math.min(total, 5))
      violations.push(`页面考试卡片数量期望 ${Math.min(total, 5)}，实际 ${snapshot.cards.length}`)
    if (!snapshot.countText) violations.push('页面缺少结果数量提示')
    if (snapshot.filterLinks.length === 0) violations.push('页面缺少使用筛选查询入口')
  }
  if (expect.kind === 'CENTERS') {
    const items = ((body.items ?? []) as ResponseCenter[])
    if (snapshot.centerCards.length !== items.length)
      violations.push(`页面考点卡片数量期望 ${items.length}，实际 ${snapshot.centerCards.length}`)
    else {
      for (const [index, item] of items.entries()) {
        const card = snapshot.centerCards[index]!
        if (card.name !== item.name) violations.push(`第 ${index + 1} 张考点卡片名称期望 ${JSON.stringify(item.name)}，实际 ${JSON.stringify(card.name)}`)
        if (!card.status) violations.push(`第 ${index + 1} 张考点卡片缺少状态标签`)
        if (item.officialUrl && !card.links.some(link => link.href === item.officialUrl))
          violations.push(`第 ${index + 1} 张考点卡片缺少官网链接 ${item.officialUrl}`)
        if (item.evidence?.sourceUrl && !card.links.some(link => link.href === item.evidence?.sourceUrl))
          violations.push(`第 ${index + 1} 张考点卡片缺少证据链接 ${item.evidence.sourceUrl}`)
        if (item.sessionAvailability !== 'NO_CURRENT_SESSIONS' && !card.links.some(link => link.href.startsWith('/?')))
          violations.push(`第 ${index + 1} 张考点卡片缺少查看场次入口`)
      }
    }
  }
  if (expect.kind === 'EMPTY') {
    if (expect.suggestion && !snapshot.suggestion.includes(expect.suggestion))
      violations.push(`页面缺少建议按钮 ${JSON.stringify(expect.suggestion)}，实际 ${JSON.stringify(snapshot.suggestion)}`)
    if (snapshot.filterLinks.length === 0) violations.push('空结果页面缺少使用筛选查询入口')
  }
  if (expect.kind === 'OUT_OF_SCOPE' || expect.kind === 'RESET') {
    if (snapshot.filterLinks.length === 0) violations.push('页面缺少使用筛选查询入口')
  }
  return violations
}

async function waitForUpdatedAssistant(page: Page, previousCount: number, locale: string, timeout: number) {
  await page.waitForFunction(({ count, thinking }) => {
    const nodes = document.querySelectorAll('.turn.assistant')
    if (nodes.length <= count) return false
    const last = nodes[nodes.length - 1]
    if (!last) return false
    if (last.querySelector('.bubble.failed')) return true
    const bubble = last.querySelector('.bubble')
    if (!bubble) return false
    const text = bubble.textContent?.trim() ?? ''
    return !bubble.classList.contains('thinking') && text.length > 0 && text !== thinking
  }, { count: previousCount, thinking: THINKING[locale] ?? '' }, { timeout })
}

async function waitForCaptured(turns: CapturedTurn[], index: number, timeout: number): Promise<CapturedTurn | null> {
  const deadline = Date.now() + timeout
  while (Date.now() < deadline) {
    const slot = turns[index]
    if (slot) {
      await slot.ready
      return slot
    }
    await new Promise(resolve => setTimeout(resolve, 15))
  }
  const slot = turns[index]
  if (slot) await slot.ready
  return slot ?? null
}

interface TurnExecution {
  turn: TurnSummary
  body: ResponseBody | null
  captured: CapturedTurn | null
  uiText: string
}

async function executeStep(page: Page, caseItem: AcceptanceCase, step: AcceptanceCase['steps'][number], stepIndex: number,
  context: JudgeContext, turns: CapturedTurn[], assistantCount: number, isFirstTurn: boolean): Promise<TurnExecution> {
  const startIndex = turns.length
  const locale = caseItem.locale
  const before = assistantCount
  let actionStart = Date.now()
  let actionLabel: string
  if ('say' in step) {
    await page.locator('#rezeption-input').fill(step.say)
    actionStart = Date.now()
    actionLabel = `say=${JSON.stringify(step.say)}`
    await page.locator('.composer button[type="submit"]').click()
  } else {
    const buttons = page.locator('.turn.assistant').last().locator('.options button')
    const count = await buttons.count()
    let targetIndex = -1
    for (let index = 0; index < count; index++) {
      const label = (await buttons.nth(index).textContent())?.trim() ?? ''
      if (step.click.includes('#')) {
        if (label === step.click) { targetIndex = index; break }
      } else if (label === step.click || label.startsWith(step.click + ' #')) {
        targetIndex = index; break
      }
    }
    if (targetIndex < 0) {
      const labels: string[] = []
      for (let index = 0; index < count; index++) labels.push((await buttons.nth(index).textContent())?.trim() ?? '')
      throw new Error(`找不到可点击选项 ${JSON.stringify(step.click)}；当前选项：${JSON.stringify(labels)}`)
    }
    actionStart = Date.now()
    actionLabel = `click=${JSON.stringify(step.click)}`
    const chosen = (await buttons.nth(targetIndex).textContent())?.trim() ?? step.click
    await buttons.nth(targetIndex).click()
    log(`  动作 ${actionLabel}（实际点击 ${JSON.stringify(chosen)}）`)
  }

  // 计时口径：从用户动作（点击发送/选项）开始，到页面出现可读回复或失败提示为止。
  let uiError: string | null = null
  try {
    await waitForUpdatedAssistant(page, before, locale, TURN_DISPLAY_TIMEOUT_MS)
  } catch {
    uiError = `页面在 ${TURN_DISPLAY_TIMEOUT_MS}ms 内未显示本轮结果`
  }
  const ms = Date.now() - actionStart
  const captured = await waitForCaptured(turns, startIndex, 1_500)
  const apiMs = captured ? Math.max(0, captured.capturedAt - actionStart) : null

  const lastBubble = page.locator('.turn.assistant').last().locator('.bubble').first()
  const uiText = (await lastBubble.textContent().catch(() => ''))?.trim() ?? ''
  const failedBubble = await page.locator('.turn.assistant').last().locator('.bubble.failed').count() > 0

  let observed: ObservedTurn
  let blocked = false
  let reason = ''
  if (uiError) {
    observed = { status: 0, body: null, errorCode: 'UI_TIMEOUT', requestId: null }
    reason = uiError
  } else if (captured) {
    observed = {
      status: captured.status, body: captured.body, errorCode: captured.errorCode, requestId: captured.requestId,
    }
  } else if (failedBubble) {
    observed = { status: 0, body: null, errorCode: 'CLIENT_TIMEOUT', requestId: null }
    reason = `浏览器侧失败（${JSON.stringify(uiText)}），未捕获到响应`
  } else {
    observed = { status: 0, body: null, errorCode: 'NO_RESPONSE', requestId: null }
    reason = '页面显示了回复，但未捕获到 turns 响应'
  }

  const responseBody = observed.body !== null && observed.body !== undefined
    && typeof observed.body === 'object' && !Array.isArray(observed.body)
    ? observed.body as ResponseBody : null
  let violations: string[] = []
  if (observed.status === 503 && observed.errorCode === 'AI_UNAVAILABLE') {
    blocked = true
    reason = '503 AI_UNAVAILABLE：本机模型未启动或不可用，真实模型结果待实测'
  } else if (observed.status !== 200) {
    reason = observed.status === 0
      ? (reason || '无 HTTP 响应')
      : `HTTP ${observed.status}${observed.errorCode ? ' ' + observed.errorCode : ''}`
    violations = [reason]
  } else if (responseBody) {
    violations = judgeTurn(step.expect, observed, context)
    const normalize = (value: string) => value.replace(/\s+/g, ' ').trim()
    if (failedBubble) violations.unshift(`页面显示了失败提示：${JSON.stringify(uiText)}`)
    else if (typeof responseBody.message === 'string' && normalize(uiText) !== normalize(responseBody.message))
      violations.push(`页面文本与响应 message 不一致：页面=${JSON.stringify(uiText)} 响应=${JSON.stringify(responseBody.message)}`)
    else {
      try {
        violations.push(...await checkRenderedUi(page, step.expect, responseBody))
      } catch (error) {
        violations.push(`页面 DOM 核对失败：${error instanceof Error ? error.message : String(error)}`)
      }
    }
  }

  if (reason) log(`  结果 ${reason}`)
  if (violations.length) {
    log(`  差异：${violations.join('；')}`)
  }
  log(`  耗时 页面=${ms}ms API=${apiMs ?? '-'}ms 响应状态=${observed.status} ${actionLabel}`)
  if (responseBody) log(`  实际 ${describeActual(responseBody, observed.status ?? 0)}`)

  const outcome = blocked ? 'blocked' : violations.length ? 'failed' : 'passed'
  const turn: TurnSummary = {
    step: stepIndex + 1, outcome, ms, apiMs, status: observed.status,
    code: observed.errorCode, ...(reason ? { reason } : {}), ...(isFirstTurn ? { firstTurn: true } : {}),
  }
  return { turn, body: responseBody, captured, uiText }
}

async function runCase(browser: Browser, page: Page, caseItem: AcceptanceCase, context: JudgeContext,
  turns: CapturedTurn[], state: { firstTurnClaimed: boolean; assistantCount: number }): Promise<CaseOutcome> {
  log('')
  log(`### ${caseItem.id} [${caseItem.locale}] ${caseItem.title}`)
  log(`标签：${(caseItem.tags ?? []).join(',') || '-'}；分类：${caseItem.categories.join(',')}`)
  await resetSession(page, caseItem.locale)
  state.assistantCount = 0

  const turnSummaries: TurnSummary[] = []
  let caseFailed = false
  let caseBlocked = false
  let caseReason = ''
  for (let index = 0; index < caseItem.steps.length; index++) {
    const step = caseItem.steps[index]!
    if (caseFailed || caseBlocked) {
      turnSummaries.push({ step: index + 1, outcome: 'skipped', ms: null, status: null })
      log(`  第 ${index + 1} 步 跳过（前一步未通过/阻塞）`)
      continue
    }
    log(`  第 ${index + 1} 步 期望 ${describeExpected(step.expect)}`)
    const isFirstTurn = !state.firstTurnClaimed
    if (isFirstTurn) state.firstTurnClaimed = true
    try {
      const result = await executeStep(page, caseItem, step, index, context, turns, state.assistantCount, isFirstTurn)
      turnSummaries.push(result.turn)
      state.assistantCount = await page.locator('.turn.assistant').count()
      if (result.turn.outcome === 'blocked') { caseBlocked = true; caseReason = result.turn.reason ?? '模型不可用' }
      else if (result.turn.outcome === 'failed') { caseFailed = true; caseReason = result.turn.reason ?? '断言未通过' }
    } catch (error) {
      const message = error instanceof Error ? error.message : String(error)
      turnSummaries.push({
        step: index + 1, outcome: 'failed', ms: null, status: null,
        ...(isFirstTurn ? { firstTurn: true } : {}), reason: message,
      })
      state.assistantCount = await page.locator('.turn.assistant').count().catch(() => state.assistantCount)
      caseFailed = true
      caseReason = message
      log(`  异常：${message}`)
    }
  }
  const status: CaseOutcome['status'] = caseFailed ? 'failed' : caseBlocked ? 'blocked' : 'passed'
  log(`用例结果：${status}${caseReason ? `（${caseReason}）` : ''}`)
  return {
    id: caseItem.id, locale: caseItem.locale, tags: caseItem.tags, status, turns: turnSummaries,
    ...(caseReason ? { reason: caseReason } : {}),
  }
}

function fixtureBlockedOutcomes(reason: string): CaseOutcome[] {
  return cases.map(item => ({
    id: item.id, locale: item.locale, tags: item.tags, status: 'blocked' as const,
    reason,
    // 前置数据不满足时未执行任何轮次：步骤记为跳过，与真实请求被阻塞（blocked）区分。
    turns: item.steps.map((_, index) => ({ step: index + 1, outcome: 'skipped' as const, ms: null, status: null, reason })),
  }))
}

function jsonSummary(base: string, channel: string, today: string, summary: Summary, outcomes: CaseOutcome[], fixture: FixtureCheck[],
  fixtureOk: boolean, note: string) {
  return {
    base, channel, timezone: TIMEZONE, today,
    generatedAt: new Date().toISOString(),
    note,
    fixture: { ok: fixtureOk, checks: fixture },
    summary,
    cases: outcomes.map(item => ({
      id: item.id, locale: item.locale, status: item.status, reason: item.reason ?? null,
      turns: item.turns.map(turn => ({
        step: turn.step, outcome: turn.outcome, ms: turn.ms, apiMs: turn.apiMs ?? null,
        status: turn.status, code: turn.code ?? null, firstTurn: turn.firstTurn === true,
      })),
    })),
  }
}

function printHumanSummary(summary: Summary, fixture: FixtureCheck[], base: string, channel: string, today: string,
  fixtureOk: boolean) {
  log('')
  log('════════════════ 汇总 ════════════════')
  log(`地址 ${base}；浏览器通道 ${channel}；时区 ${TIMEZONE}；北京日期 ${today}`)
  log(`前置数据：${fixtureOk ? '通过' : '不通过'}`)
  for (const item of fixture) log(`  ${item.ok ? '✓' : '✗'} ${item.name}：${item.detail}`)
  log(`用例：${summary.passed}/${summary.cases} 通过，${summary.failed} 失败，${summary.blocked} 阻塞`)
  log(`中文 ${summary.zh.passed}/${summary.zh.total}；英文 ${summary.en.passed}/${summary.en.total}`)
  log(`必问 ${summary.required.passed}/${summary.required.total}；日期 ${summary.date.passed}/${summary.date.total}`)
  if (summary.failedIds.length) log(`失败用例：${summary.failedIds.join(', ')}`)
  if (summary.blockedIds.length) log(`阻塞用例：${summary.blockedIds.join(', ')}`)
  log(`轮次：执行 ${summary.turns.executed}（通过 ${summary.turns.passed} / 失败 ${summary.turns.failed} / 阻塞 ${summary.turns.blocked}），跳过 ${summary.turns.skipped}`)
  log(`首轮单列：${summary.firstTurn ? `${summary.firstTurn.caseId} 第 ${summary.firstTurn.step} 步 ${summary.firstTurn.ms}ms ${summary.firstTurn.outcome}${summary.firstTurn.code ? ' ' + summary.firstTurn.code : ''}` : '无'}`)
  if (summary.warm.samples) {
    log(`预热后统计：${summary.warm.samples} 个样本，P95=${summary.warm.p95Ms}ms，3 秒内 ${summary.warm.within3s}/${summary.warm.samples}（${((summary.warm.within3sRatio ?? 0) * 100).toFixed(1)}%）`)
  } else log('预热后统计：无样本')
  if (summary.unmet.length) log(`未达标项：${summary.unmet.join('；')}`)
  log(`通过数/必问日期目标：${summary.passTargetMet ? '达到' : '未达到'}；性能目标：${summary.perfTargetMet ? '达到' : '未达到（或样本不足）'}`)
}

async function main() {
  log('AI Rezeption 真实浏览器验收')
  log(`开始时间（UTC）：${new Date().toISOString()}`)
  log(`Base：${BASE}；时区：${TIMEZONE}；浏览器通道：${CHANNEL}`)
  log('说明：不伪造模型结果；503 AI_UNAVAILABLE 的轮次与用例标为 blocked。首轮单独记录，不计入预热统计。')
  const definitionIssues = validateCaseDefinitions()
  if (definitionIssues.length) {
    for (const issue of definitionIssues) log(`用例定义问题：${issue}`)
    process.exitCode = 1
    log(JSON.stringify({ error: 'INVALID_CASES', issues: definitionIssues }))
    return
  }
  const today = todayInZone(new Date(), TIMEZONE)
  const pre = await preflight(today)
  log('')
  log('前置数据核对：')
  for (const item of pre.checks) log(`  ${item.ok ? '✓' : '✗'} ${item.name}：${item.detail}`)
  if (pre.issues.length) {
    log('')
    log('前置数据或环境不满足，40 条用例全部标为阻塞；未启动浏览器、未记录任何通过数。')
    for (const issue of pre.issues) log(`  - ${issue}`)
    const outcomes = fixtureBlockedOutcomes(`前置数据不符：${pre.issues.join('；')}`)
    const summary = summarize(outcomes, cases.length)
    printHumanSummary(summary, pre.checks, BASE, CHANNEL, today, false)
    log('')
    log(JSON.stringify(jsonSummary(BASE, CHANNEL, today, summary, outcomes, pre.checks, false, '前置数据/环境不满足，全部阻塞')))
    process.exitCode = 2
    return
  }

  const context: JudgeContext = { today, directory: pre.dir }
  let browser: Browser
  try {
    browser = await chromium.launch({ channel: CHANNEL, headless: true })
  } catch (error) {
    const message = `无法启动浏览器通道 ${JSON.stringify(CHANNEL)}：${error instanceof Error ? error.message : String(error)}。`
      + '请安装 Chrome，或设置 PLAYWRIGHT_CHANNEL=msedge（Windows 已装 Edge 时）后重试。'
    log('')
    log(message)
    const outcomes = fixtureBlockedOutcomes(message)
    const summary = summarize(outcomes, cases.length)
    printHumanSummary(summary, pre.checks, BASE, CHANNEL, today, true)
    log('')
    log(JSON.stringify(jsonSummary(BASE, CHANNEL, today, summary, outcomes, pre.checks, true, '浏览器启动失败，全部阻塞')))
    process.exitCode = 2
    return
  }

  const outcomes: CaseOutcome[] = []
  const turns: CapturedTurn[] = []
  const state = { firstTurnClaimed: false, assistantCount: 0 }
  try {
    const page = await openPage(browser, 'zh-CN')
    page.on('response', response => {
      const request = response.request()
      if (request.method() !== 'POST' || !request.url().endsWith('/api/v1/public/ai-rezeption/turns')) return
      const capturedAt = Date.now()
      const status = response.status()
      const requestId = response.headers()['x-request-id'] ?? null
      const slot: CapturedTurn = { status, body: null, errorCode: null, requestId, capturedAt,
        ready: Promise.resolve() }
      slot.ready = response.text().then(raw => {
        const body = readTurnBody(raw)
        slot.body = body
        slot.errorCode = typeof body?.code === 'string' ? body.code : null
      }).catch(() => {})
      turns.push(slot)
    })
    for (const caseItem of cases) {
      outcomes.push(await runCase(browser, page, caseItem, context, turns, state))
    }
  } catch (error) {
    log('')
    log(`执行中断：${error instanceof Error ? error.stack ?? error.message : String(error)}`)
    process.exitCode = 1
  } finally {
    await browser.close().catch(() => {})
  }

  const summary = summarize(outcomes, cases.length)
  printHumanSummary(summary, pre.checks, BASE, CHANNEL, today, true)
  log('')
  log(JSON.stringify(jsonSummary(BASE, CHANNEL, today, summary, outcomes, pre.checks, true,
    '真实浏览器执行结果；未包含模拟响应')))
  if (process.exitCode === undefined) process.exitCode = summary.accepted ? 0 : 1
  else if (process.exitCode === 1) process.exitCode = 1
}

main().catch(error => {
  process.stderr.write(`验收执行器异常：${error instanceof Error ? error.stack ?? error.message : String(error)}\n`)
  process.exitCode = 1
})
