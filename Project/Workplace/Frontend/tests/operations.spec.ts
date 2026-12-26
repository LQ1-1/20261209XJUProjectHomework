import { expect, test, type Page } from '@playwright/test'
import { existing, now, policy, preview } from './operations-fixture'
import type { Kind } from '../src/admin/review/model'

const button = (p: Page, name: string) => p.getByRole('button', { name, exact: true })
async function setup(page: Page, kind: Kind = 'FIRST_BATCH', owner = false, exceptions: unknown[] = []) {
  const data = preview(kind)
  const writes: { path: string; token?: string; body: unknown }[] = []
  const queries: URL[] = []
  const errors: string[] = []
  page.on('pageerror', error => errors.push(error.message))
  let thresholds = { percent: 30, minimum: 5, absolute: 100 }
  const reads: Record<string, unknown> = {
    'auth/me': { id: 1, username: 'editor', role: owner ? 'SUPER_ADMIN' : 'ADMIN', enabled: true, version: 1, mustChangePassword: false },
    'auth/csrf': { headerName: 'X-Test', token: 'signed' },
    'admin/catalog/supported': {
      types: [{ id: 1, name: 'Example Test', brandId: 2, languageId: 3, levelIds: [], enabled: true }],
      brands: [{ id: 2, name: 'Example', enabled: true }], languages: [{ id: 3, names: { en: 'English' }, enabled: true }], levels: [],
    },
    'admin/geography/countries': [{ id: 5, code: 'DE', names: { zh: '德国', en: 'Germany' }, enabled: true }],
    'admin/geography/cities': [], 'admin/exams': { total: 0, items: [] }, 'admin/exams/12': existing,
    'admin/reviews': [data.task], 'admin/reviews/33': data,
    'admin/dashboard': {
      asOf: now, displayZone: 'Europe/Berlin', countries: 3, brands: 2, sources: 10, exams: 157,
      plans: [{ key: 'PAUSED', count: 1 }], pending: [{ key: kind, count: 1 }], recent: [], exceptions,
    },
    'admin/dashboard/PLANS': { total: 1, items: [{ id: 9, label: 'Paused schedule', state: 'PAUSED' }] },
    'admin/logs': { total: 21, items: [{ id: 9, category: 'COLLECTION', action: 'COLLECTION', status: 'FAILED',
      createdAt: now, httpStatus: 429, targetId: 9, reason: 'BACKOFF' }] },
    'admin/settings/missing': { planId: null, version: 2, values: thresholds, effective: thresholds },
    'admin/settings/missing/sources/9': { planId: 9, version: 8, values: null, effective: thresholds },
    'admin/settings/retention': policy, 'admin/settings/retention/sources/9': { planId: 9, version: 8, days: 35 },
  }
  await page.route('**/api/v1/**', route => {
    const req = route.request()
    const url = new URL(req.url())
    const path = url.pathname.slice('/api/v1/'.length)
    if (req.method() === 'GET') {
      queries.push(url)
      return path in reads ? route.fulfill({ json: reads[path] }) : route.abort()
    }
    const body = req.postDataJSON()
    writes.push({ path, token: req.headers()['x-test'], body })
    if (path === 'admin/reviews/33/decision') return kind === 'FIRST_BATCH'
      ? route.fulfill({ status: 409 }) : route.fulfill({ json: { ...data.task, status: 'COMPLETED' } })
    if (path.startsWith('admin/settings/missing')) {
      const planId = path.endsWith('/9') ? 9 : null
      if (!planId) {
        thresholds = body.values
        reads['admin/settings/missing/sources/9'] = { planId: 9, version: 8, values: null, effective: thresholds }
      }
      reads[path] = { planId, version: body.version + 1, values: body.values, effective: body.values ?? thresholds }
      return route.fulfill({ json: reads[path] })
    }
    if (path === 'admin/settings/retention/cleanup') return route.fulfill({ json: { stagingRows: 2, tasks: 1 } })
    return route.fulfill({ json: { ...body, planId: 9, version: body.version + 1 } })
  })
  await page.goto('/admin')
  return { data, writes, queries, errors }
}

test('dashboard opens filtered review, requires a zone and preserves input on 409', async ({ page }, info) => {
  const { writes, queries, errors } = await setup(page)
  await button(page, '仪表盘').click()
  await expect(button(page, '缺失保护')).toHaveCount(0)
  await expect(button(page, '保留策略')).toHaveCount(0)
  await expect(page.locator('.metrics')).toContainText('157')
  await expect(page.getByText(/07:07 Europe\/Berlin/)).toBeVisible()
  await page.screenshot({ path: info.outputPath('dashboard.png'), fullPage: true })
  await page.getByRole('button', { name: /首次批量审核/ }).click()
  await button(page, '查看详情').click()
  expect(queries.find(q => q.pathname.endsWith('/reviews'))?.searchParams.get('kind')).toBe('FIRST_BATCH')
  await button(page, '确认通过').click()
  const submit = page.getByRole('dialog').getByRole('button', { name: '确认通过' })
  await submit.click()
  expect(writes).toHaveLength(0)
  const zone = page.getByLabel(/已核实的全国/)
  await zone.fill('Europe/Berlin')
  await submit.click()
  await expect(page.getByText(/记录已更新/)).toBeVisible()
  await expect(zone).toHaveValue('Europe/Berlin')
  expect(writes).toEqual([{ path: 'admin/reviews/33/decision', token: 'signed',
    body: { action: 'APPROVE', version: 2, businessVersion: 7, archiveTimezone: 'Europe/Berlin' } }])
  expect(errors).toEqual([])
})

test('dashboard highlights exceptions, jumps to collection logs and clears every filter', async ({ page }, info) => {
  const { queries } = await setup(page, 'FIRST_BATCH', false, [{ id: 9, planId: 9, status: 'FAILED', reason: 'BACKOFF',
    httpStatus: 429, createdAt: now }])
  await button(page, '仪表盘').click()
  await expect(page.getByRole('heading', { name: '采集异常' })).toBeVisible()
  await expect(page.locator('.panel').filter({ hasText: '来源计划 #9' })).toContainText('采集失败后进入退避')
  await button(page, '查看日志').click()
  await expect(page.getByRole('heading', { name: /审计日志/ })).toBeVisible()
  await expect(page.getByText('来源计划 #9')).toBeVisible()
  expect(Object.fromEntries(queries.filter(q => q.pathname.endsWith('/logs')).at(-1)!.searchParams)).toEqual({
    page: '1', size: '20', category: 'COLLECTION', action: 'COLLECTION', targetId: '9',
  })
  await page.getByLabel(/开始时间/).fill('2026-12-10T06:07')
  await button(page, '查询日志').click()
  await button(page, '清除筛选').click()
  await expect(page.getByLabel(/开始时间/)).toHaveValue('')
  await expect(page.getByLabel(/操作代码/)).toHaveValue('')
  await expect(page.getByLabel('目标对象 ID')).toHaveValue('')
  await expect(page.getByText('来源计划 #9')).toHaveCount(0)
  expect(Object.fromEntries(queries.filter(q => q.pathname.endsWith('/logs')).at(-1)!.searchParams)).toEqual({
    page: '1', size: '20',
  })
  await page.screenshot({ path: info.outputPath('logs-cleared.png'), fullPage: true })
})

test('review detail leads with the differences and keeps full rows and evidence below', async ({ page }, info) => {
  const { writes, errors } = await setup(page, 'CONFLICT')
  await button(page, '待审核').click()
  await button(page, '查看详情').click()
  const diff = page.locator('.review-diff')
  await expect(diff.getByRole('heading', { name: '需要判断的差异' })).toBeVisible()
  const dateRow = diff.locator('.diff-row').filter({ hasText: '考试开始日期' })
  await expect(dateRow.locator('.diff-before')).toHaveText('2027-02-15')
  await expect(dateRow.locator('.diff-after')).toHaveText('2027-04-05')
  const sourceRow = diff.locator('.diff-row').filter({ hasText: '官方来源' })
  await expect(sourceRow.locator('.diff-before')).toHaveText('https://example.invalid/old')
  await expect(sourceRow.locator('.diff-after')).toHaveText('https://example.invalid/new')
  await expect(page.getByRole('heading', { name: /采集记录/ })).toBeVisible()
  expect(writes).toHaveLength(0)
  expect(errors).toEqual([])
  await page.screenshot({ path: info.outputPath('review-diff.png'), fullPage: true })
  await page.setViewportSize({ width: 375, height: 820 })
  await expect(diff).toBeVisible()
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(375)
  await page.screenshot({ path: info.outputPath('review-diff-mobile.png'), fullPage: true })
})

test('drill-down scopes logs by plan and UTC interval across pages', async ({ page }, info) => {
  await page.setViewportSize({ width: 375, height: 800 })
  await page.emulateMedia({ colorScheme: 'dark' })
  const { queries, errors } = await setup(page)
  await button(page, '仪表盘').click()
  await page.getByRole('button', { name: /已暂停/ }).click()
  await button(page, '采集日志').click()
  await expect(page.getByText(/HTTP 429/)).toBeVisible()
  expect(queries.find(q => q.pathname.endsWith('/PLANS'))?.searchParams.get('state')).toBe('PAUSED')
  await page.getByLabel(/开始时间/).fill('2026-12-10T06:07')
  await page.getByLabel(/结束时间/).fill('2026-12-09T06:07')
  await button(page, '查询日志').click()
  await expect(page.getByRole('alert')).toContainText('结束时间须晚于')
  await page.getByLabel(/结束时间/).fill('2026-12-16T06:07')
  await button(page, '查询日志').click()
  await button(page, '下一页').click()
  await expect(page.getByText(/第 2 页/)).toBeVisible()
  expect(Object.fromEntries(queries.filter(q => q.pathname.endsWith('/logs')).at(-1)!.searchParams)).toEqual({
    page: '2', size: '20', category: 'COLLECTION', action: 'COLLECTION', targetId: '9',
    from: '2026-12-10T06:07:00.000Z', until: '2026-12-16T06:07:00.000Z',
  })
  await page.screenshot({ path: info.outputPath('logs.png'), fullPage: true })
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(375)
  expect(errors).toEqual([])
})

test('manual correction writes through the versioned review only', async ({ page }) => {
  const { writes, errors } = await setup(page, 'MANUAL_CHECK')
  await button(page, '待审核').click()
  await button(page, '查看详情').click()
  await button(page, '修正').click()
  await page.getByRole('dialog').getByRole('button', { name: '提交修正' }).click()
  await expect(page.getByText('审核任务 #33 已完成。')).toBeVisible()
  expect(writes).toEqual([{ path: 'admin/reviews/33/decision', token: 'signed',
    body: { action: 'CORRECT', version: 2, businessVersion: 3, correction: existing.data } }])
  expect(errors).toEqual([])
})

test('verified reschedule requires a target lookup and explicit confirmation', async ({ page }) => {
  const { writes, errors } = await setup(page, 'ANOMALY')
  await button(page, '待审核').click()
  await button(page, '查看详情').click()
  await page.getByLabel('原场次 ID').fill('12')
  await expect(button(page, '修正')).toBeDisabled()
  await button(page, '查询').click()
  await expect(page.getByText(/当前场次 #12/)).toBeVisible()
  await button(page, '修正').click()
  await page.getByLabel(/我已核对官方来源/).check()
  await button(page, '提交修正').click()
  await expect(page.getByText('审核任务 #33 已完成。')).toBeVisible()
  expect(writes[0]?.body).toEqual({ action: 'CORRECT', version: 2, businessVersion: 7, targetSessionId: 12,
    correction: { ...existing.data, examDateStart: '2027-04-05', status: 'RESCHEDULED', sourceUrls: ['https://example.invalid/new'] } })
  expect(errors).toEqual([])
})

test('expired details and a stale current session cannot be approved', async ({ page }) => {
  const { data, writes } = await setup(page, 'CONFLICT')
  data.current!.data.version = 4
  await button(page, '待审核').click()
  await button(page, '查看详情').click()
  await expect(page.getByText(/关联场次已更新/)).toBeVisible()
  await expect(button(page, '确认通过')).toHaveCount(0)
  data.task.status = 'COMPLETED'
  data.task.result = 'REJECT'
  data.detailsExpired = true
  data.rows = []
  await button(page, '刷新').click()
  await expect(page.getByText(/暂存详情已过期/)).toBeVisible()
  await expect(button(page, '修正')).toHaveCount(0)
  expect(writes).toHaveLength(0)
})

test('owner edits policy and source limit with versions and confirms cleanup', async ({ page }) => {
  const { writes, errors } = await setup(page, 'MISSING', true)
  await button(page, '系统设置').click()
  await button(page, '保留策略').click()
  await button(page, '编辑').click()
  await page.getByLabel('批次统计').fill('2')
  await button(page, '保存').click()
  await expect(page.getByRole('dialog').getByRole('alert')).toBeVisible()
  expect(writes).toHaveLength(0)
  await page.getByLabel('批次统计').fill('75')
  await button(page, '保存').click()
  await expect(page.getByText('已保存', { exact: true })).toBeVisible()
  await expect(page.getByText(/保留与核验周期 · v5/)).toBeVisible()
  expect(writes[0]?.body).toEqual({ ...policy, batchDays: 75 })
  await page.getByLabel('来源计划 ID').fill('9')
  await button(page, '查询').click()
  await button(page, '修改上限').click()
  await page.getByLabel(/最多保留天数/).clear()
  await button(page, '保存').click()
  await expect(page.getByText(/使用全局策略/)).toBeVisible()
  expect(writes[1]?.body).toEqual({ days: null, version: 8 })
  await button(page, '手动清理').click()
  await button(page, '执行清理').click()
  expect(writes).toHaveLength(2)
  await page.getByLabel(/了解删除操作/).check()
  await button(page, '执行清理').click()
  await expect(page.getByText('清理完成')).toBeVisible()
  expect(writes[2]?.path).toBe('admin/settings/retention/cleanup')
  expect(errors).toEqual([])
})

test('batch review filters invalid records and shows the affected sessions before rejection', async ({ page }) => {
  const { data, writes } = await setup(page, 'BULK_MISSING')
  data.missingSessionIds = [14, 16]
  const row = structuredClone(data.rows[0]!)
  row.id = 56
  row.valid = false
  row.data.issues = ['UNKNOWN_CITY']
  data.rows.push(row)
  await button(page, '待审核').click()
  await button(page, '查看详情').click()
  await expect(page.getByText(/缺失场次 ID/)).toContainText('#14, #16')
  await page.getByLabel('仅查看异常行').check()
  await expect(page.locator('.entry')).toHaveCount(1)
  await page.locator('.entry summary').click()
  await expect(page.getByText('UNKNOWN_CITY')).toBeVisible()
  await button(page, '拒绝').click()
  await page.getByRole('dialog').getByRole('button', { name: '拒绝' }).click()
  await expect(page.getByText(/审核任务 #33 已完成/)).toBeVisible()
  expect(writes[0]?.body).toEqual({ action: 'REJECT', version: 2, businessVersion: 7 })
})

test('an unresolved city cannot be published as a new national session', async ({ page }) => {
  const { data, writes } = await setup(page, 'ANOMALY')
  data.rows[0]!.data.issues = ['UNKNOWN_CITY']
  await button(page, '待审核').click()
  await button(page, '查看详情').click()
  await button(page, '修正').click()
  const dialog = page.getByRole('dialog')
  await expect(dialog.getByText(/请先核实未知城市/)).toBeVisible()
  await dialog.getByLabel(/我已核对官方来源/).check()
  await dialog.getByPlaceholder('Europe/Berlin').fill('Europe/Berlin')
  await button(page, '提交修正').click()
  await expect(dialog.getByRole('alert')).toContainText('未知城市')
  expect(writes).toHaveLength(0)
})

test('owner edits missing thresholds, restores inheritance and keeps conflicting input', async ({ page }) => {
  const { writes, errors } = await setup(page, 'MISSING', true)
  await button(page, '系统设置').click()
  await button(page, '缺失保护').click()
  await button(page, '修改全局阈值').click()
  const dialog = page.getByRole('dialog')
  const percent = dialog.getByLabel('缺失比例（%）')
  await percent.fill('25')
  await button(page, '保存').click()
  await expect(dialog).toHaveCount(0)
  await page.getByLabel('来源计划 ID').fill('9')
  await button(page, '查询').click()
  await button(page, '修改来源阈值').click()
  await expect(percent).toHaveValue('25')
  await percent.fill('15')
  await button(page, '保存').click()
  await button(page, '恢复全局阈值').click()
  await button(page, '保存').click()
  await expect(page.getByText('使用全局策略')).toBeVisible()
  expect(writes).toEqual([
    { path: 'admin/settings/missing', token: 'signed', body: { version: 2, values: { percent: 25, minimum: 5, absolute: 100 } } },
    { path: 'admin/settings/missing/sources/9', token: 'signed', body: { version: 8, values: { percent: 15, minimum: 5, absolute: 100 } } },
    { path: 'admin/settings/missing/sources/9', token: 'signed', body: { version: 9, values: null } },
  ])
  await page.route('**/admin/settings/missing', route => route.fulfill({ status: 409 }))
  await button(page, '修改全局阈值').click()
  await percent.fill('17')
  await button(page, '保存').click()
  await expect(dialog.getByRole('alert')).toContainText('记录已更新')
  await expect(percent).toHaveValue('17')
  expect(errors).toEqual([])
})
