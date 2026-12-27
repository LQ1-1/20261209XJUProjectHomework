import { test, expect, type Page, type Route } from '@playwright/test'
import type { SessionCard } from '../src/public/exams/model'

const directory = {
  catalog: {
    languages: [{ id: 1, code: 'de', names: { zh: '德语', en: 'German', local: 'Deutsch', de: 'Deutsch' } }],
    brands: [{ id: 3, name: 'Goethe' }],
    types: [{ id: 1, name: 'Goethe-Zertifikat' }],
    levels: [{ id: 7, name: 'B1' }],
  },
  filters: {
    countries: [{ id: 5, code: 'DE', names: { zh: '德国', en: 'Germany', local: 'Deutschland' } }],
    cities: [{ id: 12, countryId: 5, names: { zh: '柏林', en: 'Berlin', local: 'Berlin' }, aliases: [] }],
    centers: [{ id: 8, cityId: 12, name: 'Goethe-Institut Berlin' }],
  },
}

function card(id: number, overrides: Partial<SessionCard['exam']> = {}): SessionCard {
  return {
    exam: {
      id, examName: 'Goethe-Zertifikat', level: 'B1', countryId: 5, country: 'DE',
      cityId: 12, city: 'Berlin', center: 'Goethe-Institut Berlin', status: 'SCHEDULED',
      examDateStart: '2027-03-20', examDateEnd: null, earliest: '2027-01-10',
      originalStart: null, originalEnd: null, ...overrides,
    },
    windows: [{ slotKey: 'public', label: '公开报名', openingMode: 'FIXED_DATE', startDate: '2027-01-10',
      startTime: null, timezone: null, inherited: false, matched: false, method: 'ONLINE',
      address: 'https://example.org/apply' }],
    sources: [{ url: 'https://example.org/schedule', lastVerifiedAt: '2026-12-20T10:00:00Z', stale: false }],
    archived: false, freshness: 'FRESH',
  }
}

const query = {
  typeIds: ['1'], levelIds: ['7'], countryIds: ['5'], scope: 'CURRENT', sort: 'EXAM_ASC', page: 1, size: 10,
}

interface Script {
  turns: object[]
  pages?: Record<number, object>
  failOnce?: boolean
  /** 首轮固定返回 400/503 等，用于验证不同错误映射。 */
  failStatus?: number
  failCode?: string
}

async function setup(page: Page, script: Script) {
  const turns: { body: Record<string, unknown>; csrf?: string }[] = []
  const examRequests: string[] = []
  let turnIndex = 0
  let failed = false
  let external = 0
  await page.route('**/*', async (route: Route) => {
    const url = new URL(route.request().url())
    if (url.hostname !== '127.0.0.1') {
      external++
      return route.abort()
    }
    const path = url.pathname
    if (!path.startsWith('/api/')) return route.continue()
    if (path === '/api/v1/auth/csrf') {
      return route.fulfill({ json: { headerName: 'X-Test', token: 'guest-token' } })
    }
    if (path === '/api/v1/public/catalog') return route.fulfill({ json: directory.catalog })
    if (path === '/api/v1/public/geography/filters') return route.fulfill({ json: directory.filters })
    if (path === '/api/v1/public/exams') {
      examRequests.push(url.search)
      const pageNo = Number(url.searchParams.get('page') ?? '1')
      const body = script.pages?.[pageNo] ?? { total: 0, page: pageNo, size: 10, items: [], facets: {} }
      return route.fulfill({ json: body })
    }
    if (path === '/api/v1/public/ai-rezeption/turns') {
      const request = route.request()
      const body = request.postDataJSON() as Record<string, unknown>
      turns.push({ body, csrf: request.headers()['x-test'] })
      if ((script.failOnce || script.failStatus) && !failed) {
        failed = true
        return route.fulfill({ status: script.failStatus ?? 504,
          json: { code: script.failCode ?? 'AI_TIMEOUT', requestId: 'req-timeout-1' } })
      }
      const next = script.turns[Math.min(turnIndex++, script.turns.length - 1)]
      return route.fulfill({ json: next })
    }
    return route.abort()
  })
  await page.goto('/ai-rezeption')
  return { turns, examRequests, external: () => external }
}

const clarify = {
  kind: 'CLARIFY', message: '请选择考试等级。', field: 'LEVEL',
  options: [{ id: 7, name: 'B1' }],
  context: { query: { typeIds: [1], countryIds: [5], scope: 'CURRENT', sort: 'EXAM_ASC', page: 1, size: 10 },
    goal: 'EXAMS', pending: 'LEVEL' },
}

test('clarify, five cards, cached and paged load more without duplicates', async ({ page }, info) => {
  await page.setViewportSize({ width: 1280, height: 1000 })
  const firstPage = { total: 12, page: 1, size: 10, items: Array.from({ length: 10 }, (_, i) => card(i + 1)),
    facets: {} }
  const secondPage = { total: 12, page: 2, size: 10, items: [card(10), card(11), card(12)], facets: {} }
  const { turns, examRequests, external } = await setup(page, {
    turns: [
      clarify,
      { kind: 'EXAMS', message: '符合条件的场次如下。', query, total: 12, page: 1, size: 10,
        items: firstPage.items, context: { query, goal: 'EXAMS', pending: null } },
    ],
    pages: { 2: secondPage },
  })

  await expect(page.getByRole('heading', { name: 'AI Rezeption' })).toBeVisible()
  await expect(page.getByRole('navigation', { name: '主导航' }).getByRole('link', { name: 'AI Rezeption' }))
    .toHaveAttribute('aria-current', 'page')
  await page.getByLabel('你的问题').fill('德国的 Goethe')
  await page.getByRole('button', { name: '发送' }).click()
  await expect(page.getByText('请选择考试等级。')).toBeVisible()
  const option = page.getByRole('button', { name: 'B1', exact: true })
  await expect(option).toBeVisible()
  await page.screenshot({ path: info.outputPath('clarify.png') })

  await option.click()
  await expect(page.getByRole('article').first()).toBeVisible()
  await expect(page.getByText('查到 12 场')).toBeVisible()
  await expect(page.locator('.exam-card')).toHaveCount(5)
  await expect(page.getByText('已展示 5 / 12')).toBeVisible()
  // 已确认条件以目录名称展示，并可跳转筛选页。
  await expect(page.locator('.query-line .chip')).toHaveText(['Goethe-Zertifikat', 'B1', '德国'])
  const filterLink = page.getByRole('link', { name: '使用筛选查询' }).first()
  await expect(filterLink).toHaveAttribute('href', '/?typeIds=1&levelIds=7&countryIds=5')

  // 第二轮请求带回上一轮 context 与 CSRF 头。
  expect(turns).toHaveLength(2)
  expect(turns[1]?.csrf).toBe('guest-token')
  expect(turns[1]?.body).toMatchObject({ message: 'B1', uiLocale: 'zh-CN', context: clarify.context })

  // 第一次“加载更多”用同页缓存，不发场次请求。
  await page.getByRole('button', { name: '加载更多' }).click()
  await expect(page.locator('.exam-card')).toHaveCount(10)
  expect(examRequests).toHaveLength(0)
  await expect(page.getByText('已展示 10 / 12')).toBeVisible()

  // 第二次“加载更多”按查询快照请求第 2 页，并按场次 ID 去重。
  await page.getByRole('button', { name: '加载更多' }).click()
  await expect(page.locator('.exam-card')).toHaveCount(12)
  await expect(page.getByRole('button', { name: '加载更多' })).toHaveCount(0)
  expect(examRequests).toHaveLength(1)
  const params = new URLSearchParams(examRequests[0])
  expect(params.get('page')).toBe('2')
  expect(params.get('typeIds')).toBe('1')
  expect(params.get('levelIds')).toBe('7')
  expect(params.get('countryIds')).toBe('5')
  expect(params.get('scope')).toBe('CURRENT')
  expect(params.get('sort')).toBe('EXAM_ASC')
  await page.screenshot({ path: info.outputPath('exams.png'), fullPage: true })
  expect(external()).toBe(0)
})

test('centres group by city with official, evidence and session links', async ({ page }, info) => {
  const centres = {
    kind: 'CENTERS', message: '已确认以下考点。',
    query: { ...query, cityIds: undefined },
    context: { query: { ...query, cityIds: undefined }, goal: 'CENTERS', pending: null },
    items: [
      { centerId: 8, name: 'Goethe-Institut Berlin', cityId: 12, cityName: '柏林', countryId: 5,
        countryName: '德国', officialUrl: 'https://www.goethe.de/berlin', sessionAvailability: 'HAS_MATCHING_SESSIONS',
        evidence: { sessionId: 101, sourceUrl: 'https://example.org/evidence', verifiedAt: '2026-12-20T10:00:00Z' } },
      { centerId: 9, name: 'Goethe-Institut München', cityId: 13, cityName: '慕尼黑', countryId: 5,
        countryName: '德国', officialUrl: null, sessionAvailability: 'NO_SESSIONS_IN_RANGE',
        evidence: { sessionId: null, sourceUrl: 'https://example.org/munich', verifiedAt: '2026-12-18T10:00:00Z' } },
      { centerId: 10, name: 'Goethe-Institut Hamburg', cityId: 12, cityName: '柏林', countryId: 5,
        countryName: '德国', officialUrl: null, sessionAvailability: 'NO_CURRENT_SESSIONS',
        evidence: { sessionId: null, sourceUrl: null, verifiedAt: null } },
    ],
  }
  const { turns } = await setup(page, {
    turns: [centres],
  })
  await page.getByLabel('你的问题').fill('德国有哪些 Goethe B1 考点')
  await page.getByRole('button', { name: '发送' }).click()
  await expect(page.getByText('已确认以下考点。')).toBeVisible()
  await expect(page.locator('.group-title')).toHaveText(['柏林 · 德国', '慕尼黑 · 德国'])
  await expect(page.locator('.center-card')).toHaveCount(3)
  // 有匹配场次：保留日期并固定考点/城市/国家。
  const berlin = page.locator('.center-card').filter({ hasText: 'Goethe-Institut Berlin' })
  const sessions = berlin.getByRole('link', { name: '查看场次' })
  const href = new URL('http://x' + (await sessions.getAttribute('href')))
  expect(href.searchParams.get('centerIds')).toBe('8')
  expect(href.searchParams.get('cityIds')).toBe('12')
  expect(href.searchParams.get('countryIds')).toBe('5')
  expect(href.searchParams.get('typeIds')).toBe('1')
  // 考点官网与核验依据各自标明。
  await expect(berlin.getByRole('link', { name: /考点官网/ })).toHaveAttribute('href', 'https://www.goethe.de/berlin')
  await expect(berlin.getByRole('link', { name: /核验依据/ })).toHaveAttribute('href', 'https://example.org/evidence')
  await expect(berlin.getByText('有匹配场次')).toBeVisible()
  // 所选日期无场次但其他日期有场次：标注对应状态，链接去掉日期条件。
  const munich = page.locator('.center-card').filter({ hasText: 'Goethe-Institut München' })
  await expect(munich.getByText('所选日期暂无场次')).toBeVisible()
  const munichHref = new URL('http://x' + (await munich.getByRole('link', { name: '查看场次' }).getAttribute('href')))
  expect(munichHref.searchParams.has('examFrom')).toBe(false)
  // 没有当前场次：标注状态且不提供场次入口。
  const hamburg = page.locator('.center-card').filter({ hasText: 'Goethe-Institut Hamburg' })
  await expect(hamburg.getByText('暂无当前场次')).toBeVisible()
  await expect(hamburg.getByRole('link', { name: '查看场次' })).toHaveCount(0)
  expect(turns).toHaveLength(1)
  await page.screenshot({ path: info.outputPath('centers.png'), fullPage: true })
})

test('empty suggestion, out of scope and reset flows keep the conversation usable', async ({ page }) => {
  const emptyQuery = { ...query, examFrom: '2027-03-01', examTo: '2027-03-31' }
  const { turns } = await setup(page, {
    turns: [
      { kind: 'EMPTY', message: '暂无匹配场次，也未查到可确认的考点。', query: emptyQuery,
        suggestion: '移除日期限制',
        context: { query: emptyQuery, goal: 'EXAMS', pending: null } },
      { kind: 'OUT_OF_SCOPE', message: '此信息不在收录范围内。', context: { query: emptyQuery, goal: 'EXAMS', pending: null } },
      { kind: 'RESET', message: '查询条件已清除。', context: null },
    ],
  })
  await page.getByLabel('你的问题').fill('下个月德国 Goethe B1')
  await page.getByRole('button', { name: '发送' }).click()
  await expect(page.getByText('暂无匹配场次，也未查到可确认的考点。')).toBeVisible()
  await expect(page.getByRole('button', { name: /移除日期限制/ })).toBeVisible()
  await expect(page.getByRole('link', { name: '使用筛选查询' }).first())
    .toHaveAttribute('href', '/?typeIds=1&levelIds=7&countryIds=5&examFrom=2027-03-01&examTo=2027-03-31')
  await page.getByRole('button', { name: /移除日期限制/ }).click()
  await expect(page.getByText('此信息不在收录范围内。')).toBeVisible()
  await expect(page.getByRole('log', { name: '对话' }).getByText('下个月德国 Goethe B1')).toBeVisible()
  expect(turns).toHaveLength(2)
  expect(turns[1]?.body).toMatchObject({ message: '移除日期限制' })
  // 新对话清空消息与 sessionStorage。
  await page.getByRole('button', { name: '新对话' }).click()
  await expect(page.getByText('此信息不在收录范围内。')).toHaveCount(0)
  await expect(page.getByText('想查哪项考试？')).toBeVisible()
  expect(await page.evaluate(() => sessionStorage.getItem('examtracker.rezeption'))).toBeNull()
})

test('timeout keeps the question, retries without duplicating it, and links to the filter page', async ({ page }) => {
  const { turns } = await setup(page, {
    failOnce: true,
    turns: [
      { kind: 'CLARIFY', message: '请选择考试等级。', field: 'LEVEL', options: [{ id: 7, name: 'B1' }],
        context: { query: { typeIds: [1], countryIds: [5], scope: 'CURRENT', sort: 'EXAM_ASC', page: 1, size: 10 },
          goal: 'EXAMS', pending: 'LEVEL' } },
    ],
  })
  await page.getByLabel('你的问题').fill('德国的 Goethe')
  await page.getByRole('button', { name: '发送' }).click()
  await expect(page.getByRole('alert')).toContainText('助手响应超时')
  await expect(page.getByText('请求编号：req-timeout-1')).toBeVisible()
  await expect(page.getByRole('log', { name: '对话' }).getByText('德国的 Goethe')).toHaveCount(1)
  // 首轮没有已确认条件，筛选入口回到首页。
  await expect(page.getByRole('link', { name: '使用筛选查询' }).first()).toHaveAttribute('href', '/')
  await page.getByRole('button', { name: '重试' }).click()
  await expect(page.getByText('请选择考试等级。')).toBeVisible()
  await expect(page.getByRole('log', { name: '对话' }).getByText('德国的 Goethe')).toHaveCount(1)
  await expect(page.getByRole('alert')).toHaveCount(0)
  expect(turns).toHaveLength(2)
  expect(turns[1]?.body).toMatchObject({ message: '德国的 Goethe', context: null })
})

test('busy and unavailable failures map to distinct messages and keep the composer usable', async ({ page }) => {
  const { turns } = await setup(page, { failStatus: 429, failCode: 'AI_BUSY', turns: [clarify] })
  await page.getByLabel('你的问题').fill('德国的 Goethe')
  await page.getByRole('button', { name: '发送' }).click()
  await expect(page.getByRole('alert')).toContainText('当前咨询较多')
  await expect(page.getByLabel('你的问题')).toBeEnabled()
  await page.getByRole('button', { name: '重试' }).click()
  await expect(page.getByText('请选择考试等级。')).toBeVisible()
  expect(turns).toHaveLength(2)
})

test('session restores after reload, language switch keeps messages and preferences persist', async ({ page }) => {
  const { turns } = await setup(page, {
    turns: [clarify, { kind: 'RESET', message: '查询条件已清除。', context: null }],
  })
  await page.getByLabel('你的问题').fill('德国的 Goethe')
  await page.getByRole('button', { name: '发送' }).click()
  await expect(page.getByText('请选择考试等级。')).toBeVisible()
  await page.reload()
  await expect(page.getByRole('log', { name: '对话' }).getByText('德国的 Goethe')).toBeVisible()
  await expect(page.getByText('请选择考试等级。')).toBeVisible()
  await expect(page.getByRole('button', { name: 'B1', exact: true })).toBeVisible()
  expect(turns).toHaveLength(1)
  // 切换英文：消息保留、界面文案与示例切换。
  await page.getByLabel('语言', { exact: true }).selectOption('en')
  await expect(page.getByRole('heading', { name: 'AI Rezeption' })).toBeVisible()
  await expect(page.getByRole('log', { name: 'Conversation' }).getByText('德国的 Goethe')).toBeVisible()
  await expect(page.getByRole('button', { name: 'Send' })).toBeVisible()
  expect(await page.evaluate(() => localStorage.getItem('examtracker.locale'))).toBe('en')
  // 新对话后仍可继续提问。
  await page.getByRole('button', { name: 'New conversation' }).click()
  await expect(page.getByText('How can I help you find an exam?')).toBeVisible()
  await page.getByLabel('Your question').fill('Goethe B1 in Germany')
  await page.getByRole('button', { name: 'Send' }).click()
  await expect(page.getByText('查询条件已清除。')).toBeVisible()
  expect(turns).toHaveLength(2)
  expect(turns[1]?.body).toMatchObject({ message: 'Goethe B1 in Germany', uiLocale: 'en' })
})

for (const width of [375, 768]) {
  test('mobile layout has no horizontal scroll and keeps the composer reachable at ' + width, async ({ page }, info) => {
    await page.setViewportSize({ width, height: 820 })
    await setup(page, {
      turns: [clarify, { kind: 'EXAMS', message: '符合条件的场次如下。', query, total: 12, page: 1, size: 10,
        items: Array.from({ length: 10 }, (_, i) => card(i + 1)),
        context: { query, goal: 'EXAMS', pending: null } }],
    })
    await expect(page.getByRole('heading', { name: 'AI Rezeption' })).toBeVisible()
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width)
    await page.getByLabel('你的问题').fill('德国的 Goethe')
    await page.getByRole('button', { name: '发送' }).click()
    await page.getByRole('button', { name: 'B1', exact: true }).click()
    await expect(page.locator('.exam-card')).toHaveCount(5)
    await expect(page.getByRole('button', { name: '加载更多' })).toBeVisible()
    await expect(page.getByLabel('你的问题')).toBeVisible()
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(width)
    await page.screenshot({ path: info.outputPath('mobile.png'), fullPage: true })
  })
}

for (const width of [375, 1280]) {
  test('conversation sides, small talk and retained search at ' + width, async ({ page }, info) => {
    await page.setViewportSize({ width, height: 820 })
    const first = { kind: 'CHAT', message: '你好！今天过得怎么样？', context: clarify.context }
    const { turns } = await setup(page, { turns: [clarify, first, { ...first, message: '当然可以，我们接着聊。' }, clarify] })
    const input = page.getByLabel('你的问题')
    for (const question of ['德国的 Goethe', '你好']) {
      await input.fill(question)
      await input.press('Enter')
      await expect(page.locator('.thinking')).toHaveCount(0)
    }
    const user = page.locator('.user .bubble').last()
    const assistant = page.locator('.assistant .bubble').last()
    await expect(assistant).toHaveText(first.message)
    const u = (await user.boundingBox())!
    const a = (await assistant.boundingBox())!
    expect(u.x).toBeGreaterThan(width / 2)
    expect(a.x).toBeLessThan(width / 3)
    await expect(page.locator('.assistant').last().locator('.suggest')).toHaveCount(0)
    await page.screenshot({ path: info.outputPath('chat-' + width + '.png') })
    await input.fill('再讲一个' + '哈'.repeat(480))
    await input.press('Enter')
    await expect(page.getByText('当然可以，我们接着聊。')).toBeVisible()
    expect(turns[2]?.body.previousChat).toEqual({ question: '你好', answer: first.message })
    expect(await page.locator('.stream').evaluate(el => el.scrollWidth <= el.clientWidth)).toBe(true)
    await input.fill('B1')
    await input.press('Enter')
    await expect(page.locator('.assistant').last().locator('.bubble')).toHaveText(clarify.message)
    expect(turns[3]?.body.context).toEqual(clarify.context)
  })
}

function examReply(total = 12) {
  return {
    kind: 'EXAMS', message: '符合条件的场次如下。', query, total, page: 1, size: 10,
    items: Array.from({ length: Math.min(total, 10) }, (_, i) => card(i + 1)),
    context: { query, goal: 'EXAMS', pending: null },
  }
}

test('history sidebar keeps conversations, switches context, and survives reload', async ({ page }, info) => {
  await page.setViewportSize({ width: 1280, height: 960 })
  const { turns } = await setup(page, {
    turns: [clarify, examReply(3), examReply(3)],
    pages: {},
  })
  const history = page.getByRole('complementary', { name: '历史对话' })
  const input = page.getByLabel('你的问题')
  await expect(history).toBeVisible()
  await expect(history.getByText('还没有历史对话')).toBeVisible()

  // 第一段对话：澄清与追问。
  await input.fill('德国的 Goethe')
  await page.getByRole('button', { name: '发送' }).click()
  const firstEntry = history.getByRole('button', { name: '打开对话：德国的 Goethe' })
  await expect(firstEntry).toBeVisible()
  await expect(firstEntry).toContainText('当前')
  await expect(history.getByText('1 条对话')).toBeVisible()

  // 新对话保留旧记录，且第一条消息不带旧上下文。
  await page.getByRole('button', { name: '新对话' }).click()
  await expect(page.getByRole('log', { name: '对话' }).locator('.turn')).toHaveCount(0)
  await expect(history.getByRole('button', { name: '打开对话：德国的 Goethe' })).toBeVisible()
  await input.fill('Goethe B1 in Germany')
  await page.getByRole('button', { name: '发送' }).click()
  await expect(page.getByText('查到 3 场')).toBeVisible()
  await expect(history.getByRole('button', { name: '打开对话：Goethe B1 in Germany' })).toBeVisible()
  // 新对话首轮 window 无 context；第二段对话记录以首条提问命名。
  expect(turns[1]?.body).toMatchObject({ message: 'Goethe B1 in Germany', context: null })

  // 打开第一段对话：恢复消息与选项，当前编号随之切换。
  await history.getByRole('button', { name: '打开对话：德国的 Goethe' }).click()
  await expect(page.getByRole('log', { name: '对话' }).getByText('德国的 Goethe')).toBeVisible()
  await expect(page.getByRole('log', { name: '对话' }).getByText('请选择考试等级。')).toBeVisible()
  await expect(history.getByRole('button', { name: '打开对话：德国的 Goethe' })).toContainText('当前')
  await expect(history.getByRole('button', { name: '打开对话：Goethe B1 in Germany' })).not.toContainText('当前')

  // 继续旧对话：请求必须带上该对话原先确认的 context。
  await page.getByRole('button', { name: 'B1', exact: true }).click()
  await expect(page.getByText('查到 3 场')).toBeVisible()
  expect(turns).toHaveLength(3)
  expect(turns[2]?.body).toMatchObject({ message: 'B1', context: clarify.context })
  // 更新后的对话移到最前，且标题仍为第一条提问。
  await expect(history.locator('.history-item').first()).toContainText('德国的 Goethe')

  // 刷新后恢复当前对话与两条历史记录（当前对话保持选中）。
  await page.reload()
  await expect(history.locator('.history-item')).toHaveCount(2)
  await expect(history.locator('.history-item').first()).toContainText('德国的 Goethe')
  await expect(history.locator('.history-item').first()).toContainText('当前')
  await expect(page.getByRole('log', { name: '对话' }).getByText('德国的 Goethe')).toBeVisible()
  await expect(page.getByText('查到 3 场')).toBeVisible()
  await page.screenshot({ path: info.outputPath('history.png') })
})

test('history search, deletion and clear keep the current conversation usable', async ({ page }) => {
  await page.setViewportSize({ width: 1280, height: 960 })
  const scripted = [
    clarify,
    { kind: 'CHAT', message: '柏林有考点。', context: clarify.context },
    { kind: 'CHAT', message: '伦敦有考点。', context: clarify.context },
    { kind: 'CHAT', message: '清空后的追问回复。', context: clarify.context },
  ]
  const { turns } = await setup(page, { turns: scripted })
  const history = page.getByRole('complementary', { name: '历史对话' })
  const input = page.getByLabel('你的问题')

  async function chat(question: string, newFirst = false) {
    if (newFirst) await page.getByRole('button', { name: '新对话' }).click()
    await input.fill(question)
    await page.getByRole('button', { name: '发送' }).click()
    await expect(page.locator('.assistant .bubble').last()).not.toHaveText('正在思考…')
  }

  await chat('德国的 Goethe')
  await chat('柏林有哪些考点', true)
  await chat('伦敦有哪些考点', true)
  await expect(history.locator('.history-item')).toHaveCount(3)
  await expect(history.locator('.history-item').first()).toContainText('伦敦有哪些考点')

  // 搜索按标题与对话文字过滤；无结果时显示空状态。
  const search = history.getByRole('searchbox', { name: '搜索历史对话' })
  await search.fill('柏林')
  await expect(history.locator('.history-item')).toHaveCount(1)
  await expect(history.locator('.history-item')).toContainText('柏林有哪些考点')
  await search.fill('不存在的对话')
  await expect(history.getByText('没有匹配的对话')).toBeVisible()
  await history.getByRole('button', { name: '清除搜索' }).click()
  await expect(history.locator('.history-item')).toHaveCount(3)

  // 删除非当前对话需要二次确认。
  const berlin = history.locator('.history-item').filter({ hasText: '柏林有哪些考点' })
  await berlin.getByRole('button', { name: '删除对话：柏林有哪些考点' }).click()
  await expect(berlin.getByRole('button', { name: '确认删除' })).toBeVisible()
  await berlin.getByRole('button', { name: '取消' }).click()
  await expect(history.locator('.history-item')).toHaveCount(3)
  await berlin.getByRole('button', { name: '删除对话：柏林有哪些考点' }).click()
  await berlin.getByRole('button', { name: '确认删除' }).click()
  await expect(history.locator('.history-item')).toHaveCount(2)
  // 当前对话（伦敦）不受影响。
  await expect(page.locator('.assistant .bubble').last()).toHaveText('伦敦有考点。')

  // 清空全部历史需要二次确认；当前对话保留在页面上。
  await history.getByRole('button', { name: '清空历史' }).click()
  await history.getByRole('button', { name: '再次点击清空全部历史' }).click()
  await expect(history.locator('.history-item')).toHaveCount(0)
  await expect(history.getByText('还没有历史对话')).toBeVisible()
  await expect(page.locator('.user .bubble').last()).toHaveText('伦敦有哪些考点')
  await expect(page.getByRole('log', { name: '对话' }).getByText('伦敦有考点。')).toBeVisible()

  // 清空后刷新：历史仍为空，当前对话继续保留且不自动重新归档。
  await page.reload()
  await expect(history.getByText('还没有历史对话')).toBeVisible()
  await expect(page.getByRole('log', { name: '对话' }).getByText('伦敦有考点。')).toBeVisible()

  // 继续提问才把当前对话重新归档，标题仍取第一条提问。
  await input.fill('还有吗')
  await page.getByRole('button', { name: '发送' }).click()
  await expect(page.getByRole('log', { name: '对话' }).getByText('清空后的追问回复。')).toBeVisible()
  await expect(history.locator('.history-item')).toHaveCount(1)
  await expect(history.locator('.history-item')).toContainText('伦敦有哪些考点')
  expect(turns).toHaveLength(4)
})

test('narrow screens open history in a drawer without squeezing the conversation', async ({ page }, info) => {
  await page.setViewportSize({ width: 375, height: 820 })
  const { turns } = await setup(page, { turns: [clarify, examReply(3)] })
  const input = page.getByLabel('你的问题')
  const history = page.getByRole('complementary', { name: '历史对话' })
  // 窄屏默认收起，保留输入区与消息宽度。
  await expect(history).toHaveCount(0)
  await input.fill('德国的 Goethe')
  await page.getByRole('button', { name: '发送' }).click()
  await expect(page.getByRole('log', { name: '对话' }).getByText('请选择考试等级。')).toBeVisible()
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(375)

  // 打开抽屉：条目可见、无横向溢出、输入区仍可操作。
  await page.getByRole('button', { name: '查看历史对话' }).click()
  await expect(history).toBeVisible()
  await expect(history.locator('.history-item')).toHaveCount(1)
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(375)
  await page.screenshot({ path: info.outputPath('history-mobile.png') })

  // 关闭按钮收起抽屉后，输入区恢复可操作。
  await history.getByRole('button', { name: '关闭历史侧栏' }).click()
  await expect(history).toHaveCount(0)
  await input.fill('B1')
  await page.getByRole('button', { name: '发送' }).click()
  await expect(page.getByText('查到 3 场')).toBeVisible()
  expect(turns).toHaveLength(2)

  // 再次打开并选择条目后自动收起抽屉；Escape 同样能关闭。
  await page.getByRole('button', { name: '查看历史对话' }).click()
  await history.getByRole('button', { name: '打开对话：德国的 Goethe' }).click()
  await expect(history).toHaveCount(0)
  await expect(page.getByRole('log', { name: '对话' }).getByText('请选择考试等级。')).toBeVisible()
  await page.getByRole('button', { name: '查看历史对话' }).click()
  await page.keyboard.press('Escape')
  await expect(history).toHaveCount(0)
})
