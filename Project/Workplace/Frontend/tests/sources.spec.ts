import { test, expect, type Page } from '@playwright/test'
import type { Access, Plan, Task, Template } from '../src/admin/sources/model'

const scope = { id: 3, countryId: 5, typeId: 1, intervalDays: 7, version: 0, enabled: true }
const stamp = '2026-12-15T02:30:00Z'
const grant = { id: 6, targetHash: 'target', access: true, extract: true, storage: true, display: true,
  evidence: 'test', restrictions: 'test', minimumDays: 1, expiresAt: null, reviewedAt: stamp, reviewedBy: 1, revokedAt: null }
const template: Template = { id: 'example', version: 2, defaults: {
  format: 'JSON', requestUrl: 'https://example.invalid/schedule', countryFilter: 'DE', timezone: null,
  rules: { rows: 'items', examName: 'name', country: 'country', date: 'date', total: 'count' }, datePattern: 'uuuu-MM-dd',
} }
const snapshot = {
  input: { name: 'Local test', templateId: template.id, templateVersion: 1, remarks: null, custom: { rules: { date: 'start' } } },
  settings: { ...template.defaults, rules: { ...template.defaults.rules, total: 'oldCount', date: 'start' } },
  permissionId: grant.id, hash: 'current', targetHash: grant.targetHash, onlineTest: null,
}
function plan(): Plan {
  return { id: 12, scope, version: 4, sourceUrl: 'https://example.invalid/reference', enabled: false, draft: snapshot,
    draftBy: 1, draftAt: stamp, live: null, draftPermission: grant, livePermission: null, verification: null,
    availableTemplate: template, ignoredVersion: null }
}

async function setup(page: Page, source: Plan, limited = false, brand = 'IELTS', candidate?: Template) {
  const writes: { path: string; method: string; body: string | null; token?: string }[] = []
  const access: Access = { lastAttemptAt: stamp, lastSuccessAt: null, lastHttpStatus: 429,
    nextAllowedAt: new Date(Date.now() + 26 * 3600000).toISOString() }
  let recent: Task[] = []
  let online = false
  await page.route('**/api/v1/**', route => {
    const request = route.request()
    const path = request.url().split('/api/v1/')[1]!
    const method = request.method()
    const respond = (json: unknown, status = 200) => route.fulfill({ status, json })
    if (method !== 'GET') writes.push({ path, method, body: request.postData(), token: request.headers()['x-test'] })
    if (path === 'auth/me') return respond({ id: 1, role: 'ADMIN', username: 'editor', version: 1, mustChangePassword: false })
    if (path === 'auth/csrf') return respond({ headerName: 'X-Test', token: 'csrf' })
    if (path.startsWith('admin/exams?')) return respond({ items: [], total: 0 })
    if (path === 'admin/geography/countries') return respond([candidate?.defaults.countryFilter === 'GB'
      ? { id: 5, code: 'GB', names: { zh: '英国', en: 'United Kingdom' } }
      : candidate ? { id: 5, code: 'SG', names: { zh: '新加坡', en: 'Singapore' } }
        : { id: 5, code: 'DE', names: { zh: '德国', en: 'Germany' } }])
    if (path === 'admin/sources/links') return respond([])
    if (path === 'admin/catalog/supported') return respond({
      types: [{ id: 1, brandId: 8, name: brand === 'IELTS' ? 'IELTS Academic' : 'Goethe-Zertifikat' }],
      brands: [{ id: 8, name: brand }], languages: [],
    })
    if (path === 'admin/sources/template-updates') return respond(source.live ? [
      { planId: 12, templateId: 'example', currentVersion: 1, availableVersion: 2 },
    ] : [])
    if (path === 'admin/sources/scopes') return respond([scope])
    if (path === 'admin/sources/templates?countryId=5&typeId=1') return respond([candidate ?? template])
    if (path === 'admin/sources?scopeId=3') return respond([source])
    if (path === 'admin/sources/12' && method === 'GET') return respond(source)
    if (path === 'admin/sources/12/dispatch') {
      if (online && recent[0]?.status === 'PENDING') {
        online = false
        return respond({ processorReady: true, state: { schedule: null, onlineTest: access, collection: null, recent } })
      }
      if (recent[0]?.status === 'PENDING') {
        recent[0].status = 'SUCCESS'
        source.version++
        source.draft = { ...snapshot, onlineTest: { hash: snapshot.hash, testedAt: stamp, outcome: 'CONFIRMED_EMPTY' } }
      }
      return respond({ processorReady: true, state: { schedule: null, onlineTest: source.draft && (recent.length || limited) ? access : null,
        collection: source.live ? access : null, recent } })
    }
    if (path.startsWith('admin/sources/12/sample?version=4')) {
      return respond({ complete: true, failure: null, total: 1, valid: 1, expiresAt: stamp,
        rows: [{ examName: 'Test', examDateStart: '2028-05-18', cityName: null, issues: [] }] })
    }
    if (path === 'admin/sources/12/dispatch/ONLINE_TEST') {
      online = true
      recent = [{ id: 19, status: 'PENDING', purpose: 'ONLINE_TEST', requestId: 51, phase: null,
        scheduledAt: stamp, finishedAt: null, reason: null }]
      return respond(recent[0], 202)
    }
    if (path === 'admin/sources/12/publish') {
      source.live = source.draft
      source.draft = null
      source.livePermission = source.draftPermission
      source.draftPermission = null
      source.verification = 'PENDING_FIRST_RECORD'
      source.version++
      return respond(source)
    }
    if (path === 'admin/sources/12' && method === 'PATCH') {
      source.enabled = request.postDataJSON().enabled
      source.version++
      return respond(source)
    }
    return route.fulfill({ status: 409 })
  })
  await page.goto('/admin')
  await page.getByRole('button', { name: '来源与采集' }).click()
  await button(page, '采集维护').click()
  await expect(page.getByText('最近任务')).toBeVisible()
  return writes
}

function button(page: Page, name: string) { return page.getByRole('button', { name, exact: true }) }
async function confirm(page: Page, name: string) {
  await button(page, name).click()
  await page.getByRole('dialog').getByRole('button', { name, exact: true }).click()
}

test('raw manual samples and files never unlock publishing, including on a phone', async ({ page }) => {
  await page.setViewportSize({ width: 375, height: 820 })
  const writes = await setup(page, plan())
  await button(page, '样本预览').click()
  const sample = '{"items":[],"count":0}'
  await page.getByLabel('粘贴样本').fill(sample)
  await button(page, '预览样本').click()
  await expect(page.getByText('仅手动预览')).toBeVisible()
  await expect(button(page, '发布配置')).toBeDisabled()
  await page.getByLabel('选择样本文件').setInputFiles({ name: 'local.json', mimeType: 'application/json', buffer: Buffer.from(sample) })
  await button(page, '预览样本').click()
  await expect(page.getByText('响应完整')).toBeVisible()
  await expect(button(page, '发布配置')).toBeDisabled()
  expect(writes).toEqual(Array(2).fill({ path: 'admin/sources/12/sample?version=4', method: 'POST', body: sample, token: 'csrf' }))
  expect(await page.evaluate(() => document.body.scrollWidth)).toBe(375)
  expect(await page.evaluate(() => JSON.stringify(localStorage))).not.toContain('items')
})

test('queued tests need a matching server result, publication and enabling are separate, cooldown persists', async ({ page }) => {
  const writes = await setup(page, plan())
  await confirm(page, '在线测试')
  await expect(page.getByText(/任务 #19 已受理/)).toBeVisible()
  await expect(button(page, '发布配置')).toBeDisabled()
  await expect(page.getByText(/已确认无记录/)).toBeVisible()
  await expect(button(page, '在线测试')).toBeDisabled()
  await confirm(page, '发布配置')
  await expect(page.getByText(/已禁用 · 等待首次记录/)).toBeVisible()
  await confirm(page, '启用来源')
  await expect(page.getByText(/已启用 · 等待首次记录/)).toBeVisible()
  await expect(page.getByText(/剩余冷却 · 2[56]:/)).toBeVisible()
  await expect(button(page, '立即采集')).toBeDisabled()
  expect(writes.map(w => [w.method, w.path, JSON.parse(w.body!)])).toEqual([
    ['POST', 'admin/sources/12/dispatch/ONLINE_TEST', { version: 4 }],
    ['POST', 'admin/sources/12/publish', { version: 5 }],
    ['PATCH', 'admin/sources/12', { version: 6, enabled: true }],
  ])
})

test('a template upgrade merges saved overrides only when requested, conflict keeps edits', async ({ page }) => {
  const source = { ...plan(), live: snapshot, livePermission: grant, draft: null, draftPermission: null }
  const writes = await setup(page, source)
  await page.getByText(/全部可用模板更新/).click()
  await button(page, '#12 · example · v1 → v2').click()
  await page.locator('summary').filter({ hasText: '模板有更新' }).click()
  await expect(page.locator('.diff').filter({ hasText: 'rules.total' })).toContainText('oldCount')
  await button(page, '编辑草稿').last().click()
  const dialog = page.getByRole('dialog')
  await dialog.getByRole('combobox', { name: '配置模板' }).selectOption('example')
  await expect(dialog.getByLabel('date', { exact: true })).toHaveValue('date')
  await button(page, '合并已保存的自定义项').click()
  await expect(dialog.getByLabel('date', { exact: true })).toHaveValue('start')
  await expect(dialog.getByLabel('total', { exact: true })).toHaveValue('count')
  await button(page, '保存草稿').click()
  await expect(dialog.getByRole('alert')).toContainText('冲突')
  await expect(dialog.getByLabel('date', { exact: true })).toHaveValue('start')
  expect(JSON.parse(writes[0]!.body!)).toEqual({ version: 4, draft: { ...snapshot.input, templateVersion: 2 } })
  await button(page, '恢复模板默认值').click()
  await expect(dialog.getByLabel('date', { exact: true })).toHaveValue('date')
})

test('disabled scope, denied permission and a server-side cooldown prevent online requests', async ({ page }) => {
  const source = { ...plan(), draftPermission: { ...grant, storage: false } }
  const writes = await setup(page, source, true)
  await expect(button(page, '在线测试')).toBeDisabled()
  await expect(page.getByText('授权不完整或已撤销')).toBeVisible()
  source.draftPermission.storage = true
  source.scope = { ...scope, enabled: false }
  await button(page, '刷新状态').click()
  await expect(page.getByText('组合已停用')).toBeVisible()
  await expect(button(page, '在线测试')).toBeDisabled()
  await page.getByLabel('语言', { exact: true }).selectOption('en')
  await expect(page.getByText('Combination disabled')).toBeVisible()
  expect(writes).toHaveLength(0)
})

test('the source panel explains a denied fetch and keeps publication locked', async ({ page }) => {
  const writes = await setup(page, plan(), false, 'Goethe')
  await page.route('**/admin/sources/12/dispatch', route => route.fulfill({ json: {
    processorReady: true, state: { schedule: null, collection: null,
      onlineTest: { lastAttemptAt: stamp, lastSuccessAt: null, lastHttpStatus: 403,
        nextAllowedAt: new Date(Date.now() + 86400000).toISOString() },
      recent: [{ id: 19, status: 'FAILED', purpose: 'ONLINE_TEST', requestId: 51,
        phase: 'FETCHING', scheduledAt: stamp, finishedAt: stamp, reason: 'ACCESS_DENIED' }] },
  } }))
  await button(page, '刷新状态').click()
  await expect(page.getByText('HTTP · 403')).toBeVisible()
  await expect(page.getByText(/来源网站拒绝请求，未解析该响应/)).toBeVisible()
  await expect(button(page, '发布配置')).toBeDisabled()
  expect(writes).toEqual([])
})

test('a racing HTTP 429 refreshes the cooldown without resubmitting a test', async ({ page }) => {
  await setup(page, plan())
  let calls = 0
  await page.route('**/admin/sources/12/dispatch', route => route.fulfill({ json: {
    processorReady: true, state: { recent: [], schedule: null, collection: null, onlineTest: {
      nextAllowedAt: new Date(Date.now() + 86400000).toISOString(), lastHttpStatus: 429,
    } },
  } }))
  await page.route('**/dispatch/ONLINE_TEST', route => {
    calls++
    return route.fulfill({ status: 429 })
  })
  await confirm(page, '在线测试')
  await expect(page.getByRole('alert')).toContainText('冷却')
  await button(page, '取消').click()
  await expect(page.getByText('HTTP · 429')).toBeVisible()
  await expect(button(page, '在线测试')).toBeDisabled()
  expect(calls).toBe(1)
})

test('an unreviewed draft does not block manual collection of the authorized live plan', async ({ page }) => {
  const live = { ...snapshot, onlineTest: { hash: snapshot.hash, testedAt: stamp, outcome: 'RECORDS' as const } }
  await setup(page, { ...plan(), enabled: true, draftPermission: null, livePermission: grant, live })
  let requestBody
  await page.route('**/admin/sources/12/dispatch', route => route.fulfill({ json: {
    processorReady: true, state: { recent: [], schedule: { pausedReason: null }, collection: null, onlineTest: null },
  } }))
  await page.route('**/dispatch/COLLECTION', route => {
    requestBody = route.request().postDataJSON()
    return route.fulfill({ status: 202, json: { id: 71 } })
  })
  await button(page, '刷新状态').click()
  await expect(button(page, '在线测试')).toBeDisabled()
  await expect(button(page, '发布配置')).toBeDisabled()
  await confirm(page, '立即采集')
  await expect(page.getByText(/任务 #71 已受理/)).toBeVisible()
  expect(requestBody).toEqual({ version: 4 })
})

for (const [brand, mode, url] of [
  ['IELTS', 'IELTS', 'https://ielts.org/test-centres'],
  ['Goethe', 'GOETHE', 'https://www.goethe.de/en/spr/prf.html'],
] as const) {
  test(brand + ' directory is lookup-only and label mapping is opt-in', async ({ page }) => {
    const external: string[] = []
    await page.route('https://**', route => { external.push(route.request().url()); return route.abort() })
    const writes = await setup(page, plan(), false, brand)
    const link = page.getByRole('link', { name: new RegExp(brand) })
    await expect(link).toHaveAttribute('href', url)
    await expect(link).toHaveAttribute('rel', 'noopener noreferrer')
    await button(page, '添加来源').click()
    const dialog = page.getByRole('dialog')
    await expect(dialog.getByLabel('实际请求地址')).toHaveValue('')
    await expect(dialog.getByLabel('官方引用地址')).toHaveValue('')
    await button(page, '取消').click()
    await button(page, '编辑草稿').click()
    const select = dialog.getByRole('combobox', { name: '考试名称解析' })
    await expect(select).toHaveValue('EXACT')
    await select.selectOption(mode)
    await button(page, '保存草稿').click()
    await expect(dialog.getByRole('alert')).toBeVisible()
    expect(JSON.parse(writes[0]!.body!).draft.custom.rules.examLabelMode).toBe(mode)
    expect(external).toEqual([])
  })
}

test('source records show live evidence on demand and clear stale counts on conflict', async ({ page }) => {
  await page.setViewportSize({ width: 375, height: 820 })
  const writes = await setup(page, { ...plan(), live: snapshot, livePermission: grant, enabled: true, verification: 'APPROVED' })
  let reads = 0
  await page.route('**/admin/sources/12/evidence?version=4', route => {
    if (++reads > 1) return route.fulfill({ status: 409 })
    return route.fulfill({ json: {
      planId: 12, version: 4, countryId: 5, typeId: 1, configHash: 'a'.repeat(64), checkedAt: stamp, verification: 'APPROVED',
      access: { taskId: 9, requestId: 10, httpStatus: 200, permissionId: 6, finishedAt: stamp },
      firstReview: { taskId: 18, batchId: 20, status: 'COMPLETED', result: 'APPROVE',
        resolvedAt: stamp, resolvedBy: 1, validRows: 2, issueRows: 1 },
      examples: [{ sessionId: 13, examDate: '2028-01-08', total: 1 }],
    } })
  })
  await button(page, '核对接入记录').click()
  await expect(page.getByText(/在线测试 #9 · 请求 #10/)).toBeVisible()
  await expect(page.getByText(/首次批量审核 #18 · 批次 #20/)).toBeVisible()
  await expect(page.getByText('#13 · 2028-01-08')).toBeVisible()
  await expect(page.getByRole('link', { name: /打开公开查询/ })).toHaveAttribute('href', '/?countryIds=5&typeIds=1')
  expect(await page.evaluate(() => document.body.scrollWidth)).toBe(375)
  await page.getByLabel('语言', { exact: true }).selectOption('en')
  await button(page, 'Check again').click()
  await expect(page.getByRole('alert')).toBeVisible()
  await expect(page.getByText('#13 · 2028-01-08')).toHaveCount(0)
  expect(writes).toHaveLength(0)
})

test('grouped drafts validate the page parameter and preserve all selectors on conflict', async ({ page }) => {
  const writes = await setup(page, plan())
  await button(page, '编辑草稿').click()
  const dialog = page.getByRole('dialog')
  await dialog.getByLabel('解析格式').selectOption('ADAPTER')
  await dialog.getByLabel('分组原文格式').selectOption('JSON')
  await dialog.getByLabel('groups', { exact: true }).fill('sections')
  await dialog.getByLabel('examName', { exact: true }).fill('group:name')
  await dialog.getByLabel('启用按页码采集').check()
  await dialog.getByLabel('当前页码路径').fill('current')
  await dialog.getByLabel('总页数路径').fill('pages')
  const url = dialog.getByLabel('实际请求地址')
  await url.fill('https://example.invalid/list?page=9&page=1')
  await button(page, '保存草稿').click()
  await expect(dialog.getByRole('alert')).toContainText('页码参数')
  expect(writes).toHaveLength(0)
  await url.fill('https://example.invalid/list?page=1')
  await button(page, '保存草稿').click()
  await expect(dialog.getByRole('alert')).toContainText('记录已更新')
  await expect(dialog.getByLabel('当前页码路径')).toHaveValue('current')
  expect(JSON.parse(writes[0]!.body!).draft.custom).toMatchObject({ format: 'ADAPTER', rules: {
    groups: 'sections', adapterFormat: 'JSON', examName: 'group:name', pageParam: 'page', maxPages: '5',
    pageNumber: 'current', pageCount: 'pages',
  } })
})

test('Singapore candidate selection is local, locked and conveys no permission', async ({ page }) => {
  const external: string[] = []
  await page.route('https://**', route => { external.push(route.request().url()); return route.abort() })
  const sg: Template = { id: 'ielts.sg.idp', version: 1, defaults: { ...template.defaults,
    countryFilter: 'SG', format: 'ADAPTER', requestUrl: 'https://ielts.idp.com/singapore/test-dates/singapore',
    rules: { ...template.defaults.rules, adapter: 'IELTS_IDP_SG' } } }
  const writes = await setup(page, plan(), false, 'IELTS', sg)
  await button(page, '添加来源').click()
  const dialog = page.getByRole('dialog')
  await dialog.getByRole('combobox', { name: '配置模板' }).selectOption(sg.id)
  await expect(dialog.getByText(/尚未通过真实在线验证/)).toBeVisible()
  await expect(dialog.getByText(/缺少年份/)).toBeVisible()
  await expect(dialog.getByLabel('实际请求地址')).toHaveCount(0)
  await expect(dialog.getByLabel('官方引用地址')).toHaveValue('')
  await dialog.getByRole('combobox', { name: '配置模板' }).selectOption('')
  await expect(dialog.getByLabel('实际请求地址')).toHaveValue('')
  expect(writes).toEqual([])
  expect(external).toEqual([])
})

test('multi-page previews use ordered UTF-8 bytes without sending file names', async ({ page }) => {
  const source = structuredClone(plan())
  Object.assign(source.draft!.settings.rules, { pageParam: 'page', maxPages: '10', pageNumber: 'num', pageCount: 'pages' })
  const writes = await setup(page, source)
  await button(page, '样本预览').click()
  const files = ['{"num":2,"city":"新加坡"}','{"num":10}'].map((text, i) => ({
    name: 'sample-' + (i ? 10 : 2) + '.json', mimeType: 'application/json', buffer: Buffer.from(text),
  }))
  await page.getByLabel('选择样本文件').setInputFiles([...files].reverse())
  await expect(page.getByText('sample-2.json')).toBeVisible()
  await button(page, '预览样本').click()
  await expect(page.getByText('仅手动预览')).toBeVisible()
  expect(writes[0]?.path).toBe('admin/sources/12/sample?version=4&pageSizes=' + files.map(f => f.buffer.length).join(','))
  expect(writes[0]?.body).toBe(files.map(f => f.buffer.toString()).join(''))
  await expect(button(page, '发布配置')).toBeDisabled()
})

const uk = 'https://www.goethe.de/ins/gb/en/m/spr/prf/gzb1.cfm'
const gb: Template = { id: 'goethe.zertifikat.gb', version: 1, defaults: { ...template.defaults,
  countryFilter: 'GB', format: 'ADAPTER', requestUrl: '', rules: { ...template.defaults.rules, adapter: 'GOETHE_DATES' } } }

test('the Goethe template follows the official URL without a separate request override', async ({ page }) => {
  const writes = await setup(page, plan(), false, 'Goethe', gb)
  await button(page, '添加来源').click()
  const dialog = page.getByRole('dialog')
  await dialog.getByLabel('名称', { exact: true }).fill('Goethe GB B1')
  await dialog.getByRole('combobox', { name: '配置模板' }).selectOption(gb.id)
  await expect(dialog.getByText(/根据页面内的结构化日程/)).toBeVisible()
  await expect(dialog.getByLabel('实际请求地址')).toHaveCount(0)
  const citation = dialog.getByLabel('官方引用地址')
  await citation.fill(uk.replace('gzb1', 'gzb2'))
  await expect(dialog.locator('.snapshot')).toContainText('gzb2.cfm')
  await citation.fill(uk)
  await expect(dialog.locator('.snapshot')).toContainText(uk)
  await button(page, '保存草稿').click()
  await expect.poll(() => writes.length).toBe(1)
  expect(JSON.parse(writes[0]!.body!)).toMatchObject({ sourceUrl: uk,
    draft: { templateId: gb.id, templateVersion: 1, custom: null } })
})

test('recheck a waiting UK link without changing another URL in the form', async ({ page }) => {
  await page.setViewportSize({ width: 375, height: 820 })
  await setup(page, plan(), false, 'Goethe', gb)
  let matched = false
  await page.route('**/admin/sources/links', route => {
    if (route.request().method() === 'GET') return route.fulfill({ json: [{ sourceId: 2,
      planId: matched ? 12 : null, url: uk, name: null, state: matched ? 'DRAFT' : 'WAITING', updatedAt: stamp }] })
    expect(route.request().postDataJSON()).toEqual({ url: uk })
    matched = true
    return route.fulfill({ json: { sourceId: 2, duplicate: true } })
  })
  await page.locator('button.return').click()
  const next = uk.replace('gzb1', 'gzc1')
  await page.getByLabel('Goethe 考试日程链接').fill(next)
  await button(page, '重新匹配模板').click()
  await expect(page.locator('.link-row')).toContainText('草稿待核验')
  await expect(page.getByText(/已匹配采集计划/)).toBeVisible()
  await expect(page.getByLabel('Goethe 考试日程链接')).toHaveValue(next)
  await expect(button(page, '重新匹配模板')).toHaveCount(0)
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(375)
})

test('preview distinguishes a missing Goethe schedule from a multi-day record', async ({ page }) => {
  await setup(page, plan(), false, 'Goethe', gb)
  let first = true
  await page.route('**/admin/sources/12/sample?version=4', route => {
    if (first) {
      first = false
      return route.fulfill({ json: { complete: false, failure: 'GOETHE_NO_SCHEDULE', total: 0, valid: 0, rows: [] } })
    }
    return route.fulfill({ json: { complete: true, failure: null, total: 1, valid: 1, rows: [
      { examName: 'Goethe-Zertifikat', levelName: 'B1', examDateStart: '2031-05-04', examDateEnd: '2031-05-05',
        cityName: 'London', centerName: 'Goethe-Institut London', issues: [] }] } })
  })
  await button(page, '样本预览').click()
  await page.getByLabel('粘贴样本').fill('<div>Loading...</div>')
  await button(page, '预览样本').click()
  await expect(page.getByText(/没有可核实的成人整场考试日程/)).toBeVisible()
  await page.getByLabel('粘贴样本').fill('<html>sample</html>')
  await button(page, '预览样本').click()
  await expect(page.getByText('Goethe-Zertifikat · B1 · 2031-05-04 – 2031-05-05 · London · Goethe-Institut London')).toBeVisible()
})

test('online diagnostics distinguish access, schedule, and location failures', async ({ page }) => {
  await setup(page, plan(), false, 'Goethe', gb)
  await page.route('**/admin/sources/12/dispatch', route => route.fulfill({ json: {
    processorReady: true, state: { schedule: null, onlineTest: null, collection: null,
      recent: ['ACCESS_DENIED', 'GOETHE_NO_SCHEDULE', 'UNRESOLVED_LOCATION'].map((reason, id) => ({
        id, purpose: 'ONLINE_TEST', status: 'FAILED', scheduledAt: stamp, finishedAt: stamp, reason,
      })) },
  } }))
  await button(page, '刷新状态').click()
  await expect(page.getByText(/来源网站拒绝请求/)).toBeVisible()
  await expect(page.getByText(/没有可核实的成人整场考试日程/)).toBeVisible()
  await expect(page.getByText(/城市或考点未匹配/)).toBeVisible()
})

test('dispatch names the Chrome backend and distinguishes an unavailable browser from HTTP denial', async ({ page }) => {
  await setup(page, plan(), false, 'Goethe', gb)
  await page.route('**/admin/sources/12/dispatch', route => route.fulfill({ json: {
    processorReady: true, state: { schedule: null, onlineTest: null, collection: null,
      onlineTestMode: 'CHROME', collectionMode: 'CHROME',
      recent: [{ id: 29, purpose: 'ONLINE_TEST', status: 'FAILED', scheduledAt: stamp, finishedAt: stamp,
        reason: 'BROWSER_UNAVAILABLE' }] },
  } }))
  await button(page, '刷新状态').click()
  await expect(page.getByText(/获取方式为 Playwright/)).toHaveCount(2)
  await expect(page.getByText(/后端无法启动 Chrome/)).toBeVisible()
  await expect(page.getByText(/来源网站拒绝请求/)).toHaveCount(0)
  await button(page, '在线测试').click()
  await expect(page.getByRole('dialog').getByText(/短暂打开独立窗口/)).toBeVisible()
})
