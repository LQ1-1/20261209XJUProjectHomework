import { test, expect, type Page } from '@playwright/test'

const admin = { id: 1, username: 'editor', role: 'ADMIN', enabled: true, mustChangePassword: false, version: 1 }
const owner = { ...admin, id: 2, username: 'owner', role: 'SUPER_ADMIN' }
const catalog = {
  types: [{ id: 1, name: 'Test A', brandId: 2, languageId: 3, levelIds: [], enabled: true, version: 0 }],
  brands: [{ id: 2, name: 'Example', enabled: true, version: 0 }],
  languages: [{ id: 3, names: { en: 'English' }, enabled: true, version: 0 }], levels: [],
}

async function setup(page: Page, account?: typeof admin) {
  const state = { account, expired: false }
  const writes: { path: string; method: string; token?: string; data: unknown }[] = []
  await page.route('**/api/v1/**', route => {
    const req = route.request()
    const path = new URL(req.url()).pathname.slice('/api/v1/'.length)
    const method = req.method()
    if (path === 'auth/me') return state.account && !state.expired
      ? route.fulfill({ json: state.account }) : route.fulfill({ status: 401 })
    if (path === 'auth/csrf') return route.fulfill({ json: {
      headerName: 'X-Test', token: state.account ? 'signed' : 'guest',
    } })
    if (method !== 'GET') {
      writes.push({ path, method, token: req.headers()['x-test'], data: req.postDataJSON() })
      if (state.expired) return route.fulfill({ status: 403 })
      if (path === 'auth/login') state.account = { ...admin, mustChangePassword: true }
      if (path === 'auth/logout') state.account = undefined
      if (path === 'admin/accounts/1' && method === 'PATCH') return route.fulfill({ status: 204 })
      if (path.startsWith('admin/')) return route.fulfill({ status: 409 })
      return route.fulfill({ status: 204 })
    }
    if (path === 'admin/accounts') return route.fulfill({ json: [owner, admin] })
    if (path === 'admin/catalog' || path === 'admin/catalog/supported') return route.fulfill({ json: catalog })
    if (path === 'admin/geography/countries') return route.fulfill({ json: [
      { id: 5, code: 'DE', names: { zh: '德国', en: 'Germany' }, enabled: true, version: 2 },
    ] })
    if (path === 'admin/geography/cities') return route.fulfill({ json: [] })
    if (path === 'admin/exams') return route.fulfill({ json: { items: [], total: 0 } })
    return route.abort()
  })
  await page.goto('/admin')
  return { state, writes }
}

test('login rotates CSRF, mandatory change blocks navigation and signs out', async ({ page }) => {
  const { writes } = await setup(page)
  await page.getByLabel('用户名').fill(admin.username)
  await page.getByLabel('密码').fill('test-old-only')
  await page.getByRole('button', { name: '管理员登录' }).click()
  await expect(page.getByText(/首次登录须更改/)).toBeVisible()
  await expect(page.getByRole('navigation')).toHaveCount(0)
  await page.getByLabel('当前密码').fill('test-old-only')
  await page.getByLabel('新密码', { exact: true }).fill('test-new-only')
  await page.getByLabel('确认新密码').fill('test-new-only')
  await page.getByRole('button', { name: '保存' }).click()
  await expect(page.getByText(/密码已修改/)).toBeVisible()
  expect(writes.map(w => [w.path, w.token])).toEqual([
    ['auth/login', 'guest'], ['auth/password', 'signed'], ['auth/logout', 'signed'],
  ])
  expect(await page.evaluate(() => JSON.stringify(localStorage))).not.toMatch(/test-old|test-new|signed/)
})

test('only ordinary accounts have controls and changes use the displayed version', async ({ page }) => {
  const { writes } = await setup(page, owner)
  await page.getByRole('button', { name: '系统设置' }).click()
  await page.getByRole('button', { name: '账户管理' }).click()
  await expect(page.locator('.record').filter({ hasText: 'owner' }).getByRole('button')).toHaveCount(0)
  await page.getByRole('button', { name: '禁用' }).click()
  await page.getByRole('dialog').getByRole('button', { name: '禁用' }).click()
  await expect(page.getByText('已保存')).toBeVisible()
  expect(writes).toEqual([{ path: 'admin/accounts/1', method: 'PATCH', token: 'signed', data: { version: 1, enabled: false } }])
})

test('ordinary administrator can edit a dictionary, expiry clears the editor without retrying', async ({ page }) => {
  const { state, writes } = await setup(page, admin)
  await page.getByRole('button', { name: '基础数据' }).click()
  await page.getByRole('button', { name: '考试字典' }).click()
  await expect(page.getByText('账户管理')).toHaveCount(0)
  await page.getByRole('button', { name: '编辑' }).click()
  await page.getByLabel('名称', { exact: true }).fill('Test B')
  state.expired = true
  await page.getByRole('button', { name: '保存' }).click()
  await expect(page.getByText(/会话已失效/)).toBeVisible()
  await expect(page.getByRole('dialog')).toHaveCount(0)
  expect(writes).toHaveLength(1)
  expect(writes[0]?.data).toEqual({ name: 'Test B', version: 0, enabled: true, languageId: 3, brandId: 2, levelIds: [] })
})

test('mobile editor keeps the draft on conflict, including national zone and distinct registration method', async ({ page }) => {
  await page.setViewportSize({ width: 375, height: 820 })
  await page.emulateMedia({ colorScheme: 'dark' })
  const { writes } = await setup(page, admin)
  await page.getByLabel('语言', { exact: true }).selectOption('en')
  await page.getByRole('button', { name: 'Add session' }).click()
  const dialog = page.getByRole('dialog')
  await expect(dialog.getByRole('combobox', { name: 'Exam name' })).toHaveCount(0)
  await dialog.getByRole('combobox', { name: 'Country or region' }).selectOption('5')
  await dialog.getByLabel('Time zone (IANA)', { exact: true }).fill('Europe/Berlin')
  await dialog.getByLabel('First exam date').fill('2028-03-20')
  await dialog.getByLabel('Official source 1').fill('https://example.org/source')
  await dialog.getByRole('button', { name: 'Add window' }).click()
  await dialog.getByLabel('Window key').fill('local')
  await dialog.getByLabel('Window name').fill('Public')
  await dialog.getByRole('combobox', { name: 'Registration method' }).selectOption('IN_PERSON')
  await dialog.getByRole('button', { name: 'Save' }).click()
  await expect(dialog.getByRole('alert')).toContainText('conflicts')
  await expect(dialog.getByLabel('Window name')).toHaveValue('Public')
  expect(await dialog.evaluate(el => el.scrollWidth <= el.clientWidth)).toBe(true)
  expect(writes).toHaveLength(1)
  expect(writes[0]?.data).toMatchObject({
    timezone: 'Europe/Berlin', cityId: null, published: false, sourceUrls: ['https://example.org/source'],
    windows: [{ slotKey: 'local', method: 'IN_PERSON', address: null, inheritable: false }],
  })
})

test('exam list separates status and publication, reveals reset after filtering and fits a phone', async ({ page }, info) => {
  await page.setViewportSize({ width: 375, height: 820 })
  const exams = [
    { archived: false, exam: { id: 21, examName: 'Goethe-Zertifikat', level: 'B1', country: 'DE', city: 'Berlin', center: 'Goethe-Institut Berlin',
      examDateStart: '2027-03-12', examDateEnd: null, status: 'SCHEDULED', published: true, windows: [] } },
    { archived: false, exam: { id: 22, examName: 'Goethe-Zertifikat', level: 'B2', country: 'DE', city: 'Berlin', center: null,
      examDateStart: '2027-03-18', examDateEnd: null, status: 'CANCELLED', published: false, windows: [] } },
    { archived: true, exam: { id: 23, examName: 'Goethe-Zertifikat', level: 'A2', country: 'DE', city: 'Berlin', center: null,
      examDateStart: '2026-01-18', examDateEnd: null, status: 'SCHEDULED', published: true, windows: [] } },
  ]
  const queries: URL[] = []
  await setup(page, admin)
  await page.route('**/api/v1/admin/exams**', route => {
    const url = new URL(route.request().url())
    queries.push(url)
    return route.fulfill({ json: { total: 3, items: exams } })
  })
  await page.getByRole('button', { name: '刷新' }).click()
  const rows = page.locator('.exam-row')
  await expect(rows).toHaveCount(3)
  await expect(rows.nth(0).locator('.tag[data-status=SCHEDULED]')).toHaveText('正常')
  await expect(rows.nth(0).locator('.tag-published')).toHaveText('已发布')
  await expect(rows.nth(1).locator('.tag[data-status=CANCELLED]')).toHaveText('取消')
  await expect(rows.nth(1).locator('.tag-muted').first()).toHaveText('未发布')
  await expect(rows.nth(2)).toContainText('已归档')
  await expect(rows.nth(0).getByRole('button', { name: '编辑' })).toBeVisible()
  await expect(page.getByRole('button', { name: '重置' })).toHaveCount(0)
  await page.getByLabel('场次状态').selectOption('CANCELLED')
  await expect(page.getByRole('button', { name: '重置' })).toBeVisible()
  await expect.poll(() => queries.at(-1)?.searchParams.get('statuses')).toBe('CANCELLED')
  await page.getByRole('button', { name: '重置' }).click()
  await expect(page.getByRole('button', { name: '重置' })).toHaveCount(0)
  await expect.poll(() => queries.at(-1)?.searchParams.get('statuses')).toBeNull()
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(375)
  await page.screenshot({ path: info.outputPath('exams-list-mobile.png'), fullPage: true })
})

test('editing a session uses its own windows and original version, preserving official time precision', async ({ page }) => {
  await setup(page, admin)
  const exam = {
    id: 10, examName: 'Test A', country: 'DE', examDateStart: '2028-04-15', status: 'SCHEDULED', published: true,
  }
  const data = {
    typeId: 1, levelId: null, countryId: 5, cityId: null, centerId: null, parentSessionId: null, version: 7,
    timezone: 'Europe/Berlin', status: exam.status, examDateStart: exam.examDateStart, examDateEnd: null,
    published: true, sourceUrls: ['https://example.org/schedule', 'https://example.org/other'],
    windows: [{ label: 'General', slotKey: 'public', openingMode: 'FIXED_DATE', startDate: '2028-02-04',
      startTime: '08:15:00', timezone: null, method: 'UNKNOWN', address: null, inheritable: true }],
  }
  const writes: unknown[] = []
  await page.route('**/api/v1/admin/exams**', route => {
    if (route.request().url().endsWith('/10')) {
      if (route.request().method() === 'PUT') writes.push(route.request().postDataJSON())
      return route.fulfill({ json: { id: 10, data, entryType: 'MANUAL', updatedAt: '2028-01-01T00:00:00Z' } })
    }
    return route.fulfill({ json: { total: 1, items: [{ exam, windows: [{ inherited: true }] }] } })
  })
  await page.getByRole('button', { name: '刷新' }).click()
  await page.getByRole('button', { name: '编辑' }).click()
  const dialog = page.getByRole('dialog')
  await expect(dialog.getByText('2028-04-15', { exact: true })).toBeVisible()
  await expect(dialog.getByText('08:15', { exact: true })).toBeVisible()
  await dialog.getByLabel('考试开始日期').fill('2028-04-18')
  await dialog.getByRole('button', { name: '保存' }).click()
  await expect(dialog.getByRole('alert')).toContainText('改期')
  expect(writes).toHaveLength(0)
  await dialog.getByRole('combobox', { name: '场次状态' }).selectOption('RESCHEDULED')
  await dialog.getByRole('button', { name: '保存' }).click()
  await expect(dialog).toHaveCount(0)
  expect(writes).toEqual([{ ...data, examDateStart: '2028-04-18', status: 'RESCHEDULED',
    windows: [{ ...data.windows[0], startTime: '08:15' }] }])
})

test('single link intake on mobile preserves rejected links and shows duplicates', async ({ page }, info) => {
  await page.setViewportSize({ width: 375, height: 800 })
  await setup(page, admin)
  const entries: object[] = []
  await page.route('**/admin/sources/links', route => {
    const request = route.request()
    if (request.method() === 'GET') return route.fulfill({ json: entries })
    const body = request.postDataJSON()
    expect(Object.keys(body)).toEqual(['url'])
    expect(request.headers()['x-test']).toBe('signed')
    if (body.url.includes('/ins/cn/')) return route.fulfill({ status: 409 })
    const duplicate = entries.length > 0
    if (!duplicate) entries.push({ sourceId: 2, planId: null, name: null, url: body.url, state: 'WAITING', updatedAt: '2026-12-17T01:00:00Z' })
    return route.fulfill({ json: { sourceId: 2, duplicate } })
  })
  const nav = page.getByRole('navigation', { name: '管理后台' })
  await expect(nav.getByRole('button')).toHaveCount(6)
  await nav.getByText('系统设置').click()
  await expect(nav.getByText('审计日志')).toBeVisible()
  await expect(nav.getByText(/账户管理|缺失保护|保留策略/)).toHaveCount(0)
  await nav.getByText('来源与采集').click()
  await expect(page.locator('.sources input, .sources select')).toHaveCount(1)
  const input = page.getByLabel('Goethe 考试日程链接')
  const submit = page.getByRole('button', { name: '添加来源' })
  const cn = 'https://www.goethe.de/ins/cn/en/'
  await input.fill(cn)
  await submit.click()
  await expect(input).toHaveValue(cn)
  await expect(page.getByRole('alert')).toContainText('暂不支持中国地区')
  const jp = 'https://www.goethe.de/ins/jp/ja/spr/prf/gzb1.cfm'
  await input.fill(jp)
  await submit.click()
  await expect(page.locator('.link-row')).toContainText('待核验')
  await input.fill(jp)
  await submit.click()
  await expect(page.getByText(/该链接已存在/)).toBeVisible()
  await expect(page.locator('.link-row')).toHaveCount(1)
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(375)
  await page.screenshot({ path: info.outputPath('intake.png'), fullPage: true })
})

test('saved draft opens its exact maintenance plan and returns to the simple form', async ({ page }) => {
  await setup(page, admin)
  const url = 'https://www.goethe.de/ins/sg/en/kur/prf/anm.html'
  const scope = { id: 3, countryId: 5, typeId: 1, intervalDays: 7, enabled: false, version: 0 }
  const plan = { id: 12, sourceId: 4, scope, sourceUrl: url, live: null, draft: null, enabled: false }
  const reads: Record<string, unknown> = {
    links: [{ sourceId: 4, name: 'Goethe · Singapore', planId: 12, url, state: 'DRAFT', updatedAt: '2026-12-17T01:00:00Z' }],
    scopes: [{ ...scope, id: 2 }, scope], 12: plan, 'template-updates': [], '12/dispatch': { processorReady: false, state: { recent: [] } },
  }
  await page.route('**/api/v1/admin/sources**', route => {
    const key = route.request().url().split('admin/sources')[1]!
    return route.fulfill({ json: key === '?scopeId=3' ? [{ ...plan, id: 11 }, plan] : reads[key.slice(1)] ?? [] })
  })
  await page.getByRole('button', { name: '来源与采集' }).click()
  await page.getByRole('button', { name: '维护', exact: true }).click()
  await expect(page.locator('.selector select').first()).toHaveValue('3')
  await expect(page.locator('.selector select').last()).toHaveValue('12')
  await page.locator('.return').click()
  await expect(page.getByLabel('Goethe 考试日程链接')).toBeVisible()
})
