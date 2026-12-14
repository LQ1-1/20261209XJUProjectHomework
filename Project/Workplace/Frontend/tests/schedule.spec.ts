import { test, expect, type Page } from '@playwright/test'

async function setup(page: Page) {
  const queries: URLSearchParams[] = []
  await page.route('**/api/v1/public/**', async route => {
    const url = new URL(route.request().url())
    if (url.pathname.endsWith('/catalog')) {
      return route.fulfill({ json: { languages: [{ id: 1, code: 'de', names: { zh: '德语', en: 'German' } }],
        brands: [{ id: 3, name: 'Test brand' }, { id: 4, name: 'Other' }, { id: 6, name: 'Unavailable' }],
        types: [{ id: 1, name: 'Exam' }], levels: [{ id: 7, name: 'B1' }] } })
    }
    if (url.pathname.endsWith('/filters')) {
      return route.fulfill({ json: {
        countries: [{ id: 5, code: 'CN', names: { zh: '中国', en: 'China', local: '中国' } }],
        cities: [{ id: 9, countryId: 5, aliases: ['Peking'], names: { zh: '北京', en: 'Beijing' } }],
        centers: [{ id: 8, cityId: 9, name: 'Test centre' }],
      } })
    }
    queries.push(url.searchParams)
    return route.fulfill({ json: { items: [], total: 0, page: 1, size: 20, facets: {
      countryIds: { '5': 1 }, cityIds: { '9': 2 }, centerIds: { '8': 1 },
      brandIds: { '3': 2, '4': 1 }, languageIds: { '1': 2 }, typeIds: { '1': 1 },
      levelIds: { '7': 1 }, statuses: { SCHEDULED: 1, RESCHEDULED: 1 },
    } } })
  })
  await page.goto('/')
  await expect(page.getByRole('status')).toContainText('暂无考试场次')
  return queries
}

test('system theme reacts live, manual preferences persist and preserve the query', async ({ page }, info) => {
  await page.setViewportSize({ width: 1440, height: 940 })
  const queries = await setup(page)
  await page.screenshot({ path: info.outputPath('desktop.png') })
  const root = page.locator('html')
  await page.emulateMedia({ colorScheme: 'dark' })
  await expect(root).toHaveCSS('color-scheme', 'dark')
  await page.getByLabel('主题').selectOption('light')
  await expect(root).toHaveCSS('color-scheme', 'light')
  await page.getByRole('button', { name: '国家或地区' }).click()
  await page.getByRole('checkbox', { name: '中国' }).check()
  await expect(page.getByRole('status')).toContainText('没有符合条件')
  await page.getByLabel('语言', { exact: true }).selectOption('en')
  await expect(root).toHaveAttribute('lang', 'en')
  const country = page.getByRole('button', { name: 'Country or region' })
  await expect(country).toHaveText('China')
  expect(queries.at(-1)?.get('countryIds')).toBe('5')
  expect(queries).toHaveLength(2)
  await page.reload()
  await expect(root).toHaveAttribute('lang', 'en')
  await expect(root).toHaveCSS('color-scheme', 'light')
  await page.getByLabel('Theme').selectOption('dark')
  await expect(country).toHaveText('China')
  await expect(page.getByRole('status')).toContainText('No matching exams')
  expect(queries.at(-1)?.get('countryIds')).toBe('5')
  await page.screenshot({ path: info.outputPath('dark.png') })
  await page.getByRole('button', { name: 'How it works' }).click()
  await expect(page.getByRole('dialog')).toContainText('independent directory')
  await page.keyboard.press('Escape')
  await expect(page.getByRole('dialog')).toBeHidden()
})

for (const width of [390, 768]) {
  test('staged filters on narrow screens ' + width, async ({ page }, info) => {
    await page.setViewportSize({ width, height: 844 })
    const queries = await setup(page)
    await page.screenshot({ path: info.outputPath('schedule.png') })
    const open = page.getByRole('button', { name: '筛选条件' })
    const drawer = page.getByRole('dialog')
    const examBrand = drawer.getByRole('button', { name: '考试品牌' })
    await open.click()
    await examBrand.click()
    await drawer.getByRole('checkbox', { name: 'Test brand' }).check()
    await page.keyboard.press('Escape')
    await drawer.getByLabel('关闭').click()
    await open.click()
    await expect(examBrand).toHaveText('不限')
    await examBrand.click()
    await drawer.getByRole('checkbox', { name: 'Test brand' }).check()
    await page.keyboard.press('Escape')
    await drawer.getByLabel('考试日期 开始日期').fill('2027-03-20')
    await drawer.getByLabel('考试日期 结束日期').fill('2027-03-19')
    const apply = drawer.getByRole('button', { name: '应用筛选' })
    await expect(apply).toBeDisabled()
    await drawer.getByLabel('考试日期 结束日期').fill('2027-03-21')
    await page.screenshot({ path: info.outputPath('drawer.png') })
    expect(queries).toHaveLength(1)
    await apply.click()
    await expect(page.getByRole('status')).toContainText('没有符合条件')
    expect(queries.at(-1)?.get('brandIds')).toBe('3')
    expect(queries.at(-1)?.get('examTo')).toBe('2027-03-21')
    await page.getByRole('button', { name: '重置' }).click()
    await expect(page.getByRole('status')).toContainText('暂无考试场次')
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBe(width)
  })
}

test('API errors are distinct from a successful empty response', async ({ page }) => {
  await setup(page)
  await page.route('**/exams?**', route => route.fulfill({ status: 503 }), { times: 1 })
  await page.getByRole('button', { name: '历史场次' }).click()
  await expect(page.getByRole('status')).toContainText('暂时无法获取')
  await page.getByRole('button', { name: '重新加载' }).click()
  await expect(page.getByRole('status')).toContainText('没有符合条件')
})

test('a late response cannot replace a new selection', async ({ page }) => {
  await setup(page)
  let release!: () => void
  const pending = new Promise<void>(resolve => { release = resolve })
  await page.route('**/exams?**', async route => {
    await pending
    await route.fulfill({ status: 500 })
  }, { times: 1 })
  const started = page.waitForRequest('**/exams?**')
  await page.getByRole('button', { name: '历史场次' }).click()
  await started
  await page.getByRole('button', { name: '近期场次' }).click()
  await expect(page.getByRole('status')).toContainText('暂无考试场次')
  release()
  await page.getByLabel('语言', { exact: true }).selectOption('en')
  await expect(page.getByRole('status')).toContainText('No exams listed')
})

test('published dates and official links survive a language switch without storage', async ({ browser }) => {
  const page = await browser.newPage({ locale: 'fr-FR', timezoneId: 'America/Los_Angeles' })
  await page.addInitScript(() => {
    Object.defineProperty(window, 'localStorage', { get() { throw new Error('Storage disabled') } })
  })
  await page.route('**/api/v1/public/**', route => {
    const path = new URL(route.request().url()).pathname
    if (path.endsWith('catalog')) return route.fulfill({ json: { languages: [], brands: [], types: [], levels: [] } })
    if (path.endsWith('filters')) return route.fulfill({ json: { countries: [], cities: [], centers: [] } })
    return route.fulfill({ json: {
      total: 1, size: 20, page: 1, facets: {},
      items: [{
        exam: {
          id: 1, examName: 'Test exam', status: 'SCHEDULED', countryId: 1, country: 'DE',
          examDateStart: '2027-03-20', examDateEnd: '2027-03-21', earliest: '2027-01-01',
        },
        archived: false, freshness: 'STALE', windows: [],
        sources: ['https://example.org/exam', 'data:text/plain,invalid'].map(url => ({
          url, stale: true, lastVerifiedAt: '2026-01-10T08:00:00Z',
        })),
      }],
    } })
  })
  await page.goto('/')
  const card = page.getByRole('article')
  await expect(card).toContainText('20 Mar 2027 – 21 Mar 2027')
  await expect(card).toContainText('1 Jan 2027')
  await card.getByRole('button', { name: /Details/ }).click()
  await expect(card).toContainText('No registration details have been published.')
  await expect(card.getByRole('link')).toHaveCount(1)
  await expect(card.getByRole('link')).toHaveAttribute('href', 'https://example.org/exam')
  await page.getByLabel('Language', { exact: true }).selectOption('zh-CN')
  await expect(card).toContainText('2027年3月20日 – 2027年3月21日')
  await expect(card).toContainText('信息可能已过期')
  await page.close()
})

test('multi-select counts, alias search, reload, back and forward', async ({ page }, info) => {
  const queries = await setup(page)
  const brands = page.getByRole('button', { name: '考试品牌' })
  await brands.click()
  await expect(page.getByRole('checkbox', { name: 'Unavailable' })).toBeDisabled()
  await expect(page.locator('label').filter({ hasText: 'Test brand' })).toContainText('2')
  await page.getByRole('checkbox', { name: 'Test brand' }).check()
  await page.getByRole('checkbox', { name: 'Other' }).check()
  await expect(page.getByRole('status')).toContainText('没有符合条件')
  await page.screenshot({ path: info.outputPath('multiple.png'), fullPage: true })
  expect(queries.at(-1)?.get('brandIds')).toBe('3,4')
  await page.keyboard.press('Escape')
  await page.getByRole('button', { name: '考试城市' }).click()
  await page.getByRole('searchbox').fill('peking')
  await page.getByRole('checkbox', { name: '北京' }).check()
  await expect(page.getByRole('status')).toContainText('没有符合条件')
  expect(queries.at(-1)?.get('cityIds')).toBe('9')
  const link = page.url()
  await page.reload()
  await expect(page.getByRole('button', { name: '移除北京' })).toBeVisible()
  await expect(brands).toContainText('Test brand, Other')
  await page.goBack()
  await expect(page.getByRole('button', { name: '移除北京' })).toHaveCount(0)
  await expect(brands).toContainText('Test brand, Other')
  await page.goForward()
  await expect(page).toHaveURL(link)
  await expect(page.getByRole('button', { name: '移除北京' })).toBeVisible()
})

test('a shared query restores page and zero-count choices, even missing options', async ({ page }) => {
  const queries = await setup(page)
  await page.evaluate(() => localStorage.setItem('examtracker.size', '100'))
  await page.goto('/?brandIds=6,99&statuses=CANCELLED&scope=ALL&sort=EXAM_DESC&page=3&size=10')
  await expect(page.getByRole('button', { name: '返回第一页' })).toBeVisible()
  expect(queries.at(-1)?.get('page')).toBe('3')
  expect(queries.at(-1)?.get('size')).toBe('10')
  await expect(page.getByLabel('排序方式')).toHaveValue('EXAM_DESC')
  await page.getByRole('button', { name: '考试品牌' }).click()
  await page.getByRole('checkbox', { name: 'Unavailable' }).uncheck()
  const missing = page.getByRole('checkbox', { name: '#99' })
  await expect(missing).toBeChecked()
  await missing.click()
  await expect(missing).toHaveCount(0)
  await expect(page.getByRole('status')).toContainText('没有符合条件')
  expect(queries.at(-1)?.get('page')).toBe('1')
  expect(queries.at(-1)?.has('brandIds')).toBe(false)
  await page.getByRole('button', { name: '移除取消' }).click()
  await expect(page.getByRole('status')).toContainText('没有符合条件')
  expect(queries.at(-1)?.has('statuses')).toBe(false)
})

test('mobile navigation discards the draft, restoring only committed filters', async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 })
  await setup(page)
  const original = page.url()
  await page.getByRole('button', { name: '历史场次' }).click()
  await expect(page.getByRole('status')).toContainText('没有符合条件')
  await page.getByRole('button', { name: '筛选条件' }).click()
  await page.getByRole('button', { name: '考试中心' }).click()
  await page.getByRole('checkbox', { name: 'Test centre' }).check()
  await page.goBack()
  await expect(page.getByRole('dialog')).toBeHidden()
  await expect(page).toHaveURL(original)
  await page.getByRole('button', { name: '筛选条件' }).click()
  await expect(page.getByRole('button', { name: '考试中心' })).toHaveText('不限')
})

test('changing date filters and sort resets pagination, page-size preference respects links', async ({ page }) => {
  const queries = await setup(page)
  await page.route('**/exams?**', route => {
    const query = new URL(route.request().url()).searchParams
    queries.push(query)
    return route.fulfill({ json: {
      total: 45, size: Number(query.get('size')), page: Number(query.get('page')), facets: {},
      items: [{ exam: {
        id: 1, examName: 'Test exam', status: 'SCHEDULED', countryId: 5, country: 'CN',
        cityId: 9, city: 'Beijing', examDateStart: '2027-03-20', earliest: null,
      }, archived: false, freshness: 'FRESH', windows: [], sources: [] }],
    } })
  })
  await page.goto('/?page=2&size=20')
  const card = page.getByRole('article')
  await expect(card).toContainText('北京')
  await page.getByLabel('每页条数').selectOption('10')
  await expect(card).toBeVisible()
  expect(queries.at(-1)?.get('page')).toBe('1')
  await page.getByRole('button', { name: '下一页' }).click()
  await expect(card).toBeVisible()
  expect(queries.at(-1)?.get('page')).toBe('2')
  await page.getByLabel('排序方式').selectOption('REGISTRATION_DESC')
  await expect(card).toBeVisible()
  expect(queries.at(-1)?.get('page')).toBe('1')
  await page.getByRole('button', { name: '下一页' }).click()
  await expect(card).toBeVisible()
  await page.getByLabel('报名开始日期 开始日期').fill('2027-01-01')
  await expect(card).toBeVisible()
  expect(queries.at(-1)?.get('registrationFrom')).toBe('2027-01-01')
  expect(queries.at(-1)?.get('page')).toBe('1')
  await page.goto('/?size=50')
  await expect(page.getByLabel('每页条数')).toHaveValue('50')
  await page.goto('/')
  await expect(page.getByLabel('每页条数')).toHaveValue('10')
})
