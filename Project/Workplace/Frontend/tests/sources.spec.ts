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

async function setup(page: Page, source: Plan, limited = false) {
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
    if (path === 'admin/geography/countries') return respond([{ id: 5, code: 'DE', names: { zh: '德国', en: 'Germany' } }])
    if (path === 'admin/catalog') return respond({ types: [{ id: 1, name: 'Test' }], brands: [], languages: [] })
    if (path === 'admin/sources/template-updates') return respond(source.live ? [
      { planId: 12, templateId: 'example', currentVersion: 1, availableVersion: 2 },
    ] : [])
    if (path === 'admin/sources/scopes') return respond([scope])
    if (path === 'admin/sources/templates?countryId=5&typeId=1') return respond([template])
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
    if (path === 'admin/sources/12/sample?version=4') {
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
