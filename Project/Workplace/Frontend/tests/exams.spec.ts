import { test, expect, type Page } from '@playwright/test'
import type { Batch, SessionCard } from '../src/public/exams/model'

const early: Batch = {
  slotKey: 'internal', label: '内部学员', openingMode: 'FIXED_DATE', startDate: '2027-01-12',
  startTime: null, timezone: null, inherited: true, matched: false,
  method: 'EMAIL', address: 'office@example.org',
}
const later: Batch = {
  slotKey: 'general', label: '公众报名', openingMode: 'FIXED_DATE', startDate: '2027-02-03',
  startTime: '09:15:00', timezone: 'Europe/Berlin', inherited: false, matched: true,
  method: 'ONLINE', address: 'https://booking.example.org/b1',
}
const card: SessionCard = {
  exam: {
    id: 1, examName: 'Goethe-Zertifikat', level: 'B1', countryId: 5, country: 'DE',
    cityId: 12, city: 'Munich', center: 'Sprachzentrum', status: 'SCHEDULED',
    examDateStart: '2027-03-20', examDateEnd: null, earliest: '2027-01-12',
    originalStart: null, originalEnd: null,
  },
  windows: [early, later], archived: false, freshness: 'STALE',
  sources: [
    { url: 'https://example.org/exams', lastVerifiedAt: '2026-12-13T20:00:01Z', stale: false },
    { url: 'https://example.org/schedule', lastVerifiedAt: '2026-09-01T12:30:00Z', stale: true },
  ],
}

async function setup(page: Page, items: SessionCard[], total = items.length, search = '') {
  const requests: string[] = []
  await page.route('**/*', route => {
    const url = new URL(route.request().url())
    if (url.hostname !== '127.0.0.1') {
      requests.push('external')
      return route.abort()
    }
    if (!url.pathname.startsWith('/api/')) return route.continue()
    requests.push(url.pathname)
    if (url.pathname.endsWith('/catalog')) {
      return route.fulfill({ json: { languages: [], brands: [], types: [], levels: [] } })
    }
    if (url.pathname.endsWith('/filters')) {
      return route.fulfill({ json: {
        countries: [{ id: 5, code: 'DE', names: { en: 'Germany', zh: '德国', local: 'Deutschland' } }],
        cities: [{ id: 12, countryId: 5, names: { en: 'Munich', zh: '慕尼黑', local: 'München' }, aliases: [] }],
        centers: [],
      } })
    }
    return route.fulfill({ json: {
      items, total, facets: {}, size: Number(url.searchParams.get('size')), page: Number(url.searchParams.get('page')),
    } })
  })
  await page.goto('/' + search)
  await expect(page.getByRole('article')).toHaveCount(items.length)
  return requests
}

test('compare expanded cards without requests, date conversion or lost windows', async ({ page }, info) => {
  await page.setViewportSize({ width: 1440, height: 1080 })
  const second = { ...card, exam: { ...card.exam, id: 2, examName: 'IELTS Academic', level: null,
    status: 'RESCHEDULED' as const, originalStart: '2027-03-17', examDateStart: '2027-04-10' },
    freshness: 'FRESH' as const, sources: card.sources.slice(0, 1) }
  const requests = await setup(page, [card, second], 2, '?registrationFrom=2027-02-01')
  const first = page.getByRole('article').first()
  await expect(first.getByRole('heading', { level: 2 })).toHaveText('Goethe-Zertifikat B1')
  await expect(first).toContainText('慕尼黑 · München')
  await expect(first).toContainText('2027年1月12日')
  await expect(first).toContainText('部分来源可能已过期')
  await expect(first).toContainText('2 个批次')
  await expect(first.getByRole('link')).toHaveCount(0)
  const link = page.url()
  const count = requests.length
  await page.screenshot({ path: info.outputPath('cards.png'), fullPage: true })
  await first.getByRole('button').click()
  await expect(first.locator('.batches li')).toHaveCount(2)
  await expect(first.locator('.matched')).toHaveText(/公众报名.*日期命中/)
  await expect(first.locator('.matched')).toContainText('09:15')
  await expect(first.locator('.matched')).toContainText('Europe/Berlin')
  await expect(first.locator('.batches li').first()).not.toContainText('00:00')
  await expect(first.locator('.batches li').first()).toContainText('沿用上级安排')
  await expect(first.getByRole('link', { name: /官方报名入口/ })).toHaveAttribute('href', later.address!)
  await expect(first.getByRole('link', { name: early.address! })).toHaveAttribute('href', 'mailto:' + early.address)
  await expect(first.locator('.sources a')).toHaveCount(2)
  await expect(first.locator('.sources li').first()).toContainText('2026年12月13日 20:00 UTC')
  await expect(first.locator('.sources li').last()).toContainText('信息可能已过期')
  await page.screenshot({ path: info.outputPath('expanded.png'), fullPage: true })
  await page.setViewportSize({ width: 390, height: 844 })
  await page.emulateMedia({ colorScheme: 'dark' })
  await page.screenshot({ path: info.outputPath('compare-mobile.png'), fullPage: true })
  await page.setViewportSize({ width: 1440, height: 1080 })
  const other = page.getByRole('article').last()
  await expect(other).toContainText('原考试日期 · 2027年3月17日')
  await other.getByRole('button').click()
  await expect(page.locator('.details')).toHaveCount(2)
  await page.getByLabel('语言', { exact: true }).selectOption('en')
  await expect(first.locator('.matched')).toContainText('3 Feb 2027 09:15')
  await expect(first).toContainText('2 windows')
  await expect(other.getByRole('button')).toHaveAttribute('aria-expanded', 'true')
  await first.getByRole('button').press('Enter')
  await expect(first.getByRole('button')).toHaveAttribute('aria-expanded', 'false')
  await expect(other.getByRole('button')).toHaveAttribute('aria-expanded', 'true')
  expect(page.url()).toBe(link)
  expect(requests).toHaveLength(count)
  expect(requests).not.toContain('external')
  await page.reload()
  await expect(page.locator('.details')).toHaveCount(0)
})

test('missing times, unknown addresses and text channels stay distinct on phones', async ({ page }, info) => {
  await page.setViewportSize({ width: 375, height: 812 })
  await page.emulateMedia({ colorScheme: 'dark' })
  await setup(page, [{ ...card, windows: [
    { ...later, timezone: null, address: null },
    { ...early, label: '补报名', method: 'PHONE', openingMode: 'CONTACT_CENTER', startDate: null, address: '+49 123 456' },
    { ...early, slotKey: 'other', method: 'IN_PERSON', label: '现场办理', address: 'https://example.org/text' },
  ], sources: [{ url: 'https://example.org/' + 'a'.repeat(100), stale: true, lastVerifiedAt: '2026-01-01T12:00:00Z' }] }])
  await page.getByRole('article').getByRole('button').click()
  const list = page.locator('.batches')
  await expect(list).toContainText('时区未注明')
  await expect(list).toContainText('报名地址暂未公布')
  await expect(list).toContainText('请联系考试中心')
  await expect(list.getByRole('link')).toHaveCount(1)
  await expect(list.getByRole('link')).toHaveAttribute('href', 'tel:+49123456')
  await expect(list).toContainText('https://example.org/text')
  await expect(page.locator('.sources a')).toHaveCount(1)
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBe(375)
  await page.screenshot({ path: info.outputPath('mobile.png'), fullPage: true })
})

test('archived, postponed and cancelled sessions retain sources without registration actions', async ({ page }) => {
  await setup(page, [
    { ...card, archived: true, freshness: 'ARCHIVED' },
    { ...card, exam: { ...card.exam, id: 2, status: 'POSTPONED' } },
    { ...card, exam: { ...card.exam, id: 3, status: 'CANCELLED' } },
  ], 3, '?scope=ALL')
  for (const row of await page.getByRole('article').all()) {
    await row.getByRole('button').click()
    await expect(row.locator('.batches a')).toHaveCount(0)
    await expect(row.locator('.sources a')).toHaveCount(2)
  }
  await expect(page.getByRole('article').first()).toContainText('已归档')
  await expect(page.getByRole('article').nth(1)).toContainText('新日期待定')
  await expect(page.getByRole('article').last()).toContainText('原考试日期')
})

test('numeric pagination updates the URL, closes details and restores the selected page', async ({ page }) => {
  await setup(page, [card], 240, '?scope=ALL&page=5&size=10&sort=UPDATED_DESC')
  const nav = page.getByRole('navigation', { name: '场次分页' })
  await expect(nav.locator('[aria-current]')).toHaveText('5')
  await page.getByRole('article').getByRole('button').click()
  await nav.getByRole('button', { name: '第 24 页' }).click()
  await expect(nav.locator('[aria-current]')).toHaveText('24')
  await expect(nav.getByRole('button', { name: '下一页' })).toBeDisabled()
  await expect(page.locator('.details')).toHaveCount(0)
  expect(new URL(page.url()).searchParams.get('sort')).toBe('UPDATED_DESC')
  expect(new URL(page.url()).searchParams.get('page')).toBe('24')
  await page.goBack()
  await expect(nav.locator('[aria-current]')).toHaveText('5')
})
