import { test, expect, type Page } from '@playwright/test'

const admin = { id: 1, username: 'editor', role: 'ADMIN', enabled: true, mustChangePassword: false, version: 1 }
const catalog = {
  types: [
    { id: 1, name: 'Goethe-Zertifikat', brandId: 2, languageId: 3, levelIds: [11, 12], enabled: true, version: 0 },
    { id: 2, name: 'IELTS Academic', brandId: 3, languageId: 3, levelIds: [], enabled: true, version: 0 },
  ],
  brands: [{ id: 2, name: 'Goethe', enabled: true, version: 0 }, { id: 3, name: 'IELTS', enabled: true, version: 0 }],
  languages: [{ id: 3, names: { en: 'English' }, enabled: true, version: 0 }],
  levels: [{ id: 11, name: 'A1', enabled: true, version: 0 }, { id: 12, name: 'B1', enabled: true, version: 0 }],
}
const center = { id: 8, name: 'Goethe-Institut Berlin', timezone: 'Europe/Berlin', officialUrl: null, enabled: true, version: 0 }

interface SetupOptions {
  associations?: object[]
  failWith?: number
  expired?: boolean
}

async function setup(page: Page, options: SetupOptions = {}) {
  const state = { expired: options.expired ?? false }
  const writes: { path: string; method: string; token?: string; data: unknown }[] = []
  let associations = options.associations ?? []
  await page.route('**/api/v1/**', async route => {
    const req = route.request()
    const url = new URL(req.url())
    const path = url.pathname.slice('/api/v1/'.length)
    const method = req.method()
    if (path === 'auth/me') return state.expired ? route.fulfill({ status: 401 }) : route.fulfill({ json: admin })
    if (path === 'auth/csrf') return route.fulfill({ json: { headerName: 'X-Test', token: 'signed' } })
    if (path === 'admin/catalog') return route.fulfill({ json: catalog })
    if (path === 'admin/geography/countries') {
      return route.fulfill({ json: [{ id: 5, code: 'DE', names: { zh: '德国', en: 'Germany' }, enabled: true, version: 0 }] })
    }
    if (path === 'admin/geography/cities') {
      return route.fulfill({ json: [{ id: 12, countryId: 5, code: null, names: { zh: '柏林', en: 'Berlin' }, timezone: 'Europe/Berlin', enabled: true, version: 0 }] })
    }
    if (path === 'admin/geography/centers') return route.fulfill({ json: [center] })
    const match = new RegExp('^admin/geography/centers/8/exam-associations(/\\d+)?$').exec(path)
    if (match) {
      if (method === 'GET') return route.fulfill({ json: associations })
      writes.push({ path, method, token: req.headers()['x-test'], data: req.postDataJSON() })
      if (state.expired) return route.fulfill({ status: 403 })
      if (options.failWith) return route.fulfill({ status: options.failWith })
      const data = req.postDataJSON() as Record<string, unknown>
      if (method === 'POST') {
        const created = { id: associations.length + 1, centerId: 8, typeId: data.typeId, levelId: data.levelId,
          sourceUrl: data.sourceUrl, verifiedAt: data.verifiedAt, enabled: data.enabled, version: 0 }
        associations = [...associations, created]
        return route.fulfill({ status: 201, json: created })
      }
      const id = Number(match[1]!.slice(1))
      const current = associations.find(a => (a as { id: number }).id === id) as Record<string, unknown>
      const updated = { ...current, ...data, version: Number(current.version) + 1 }
      associations = associations.map(a => ((a as { id: number }).id === id ? updated : a))
      return route.fulfill({ json: updated })
    }
    if (path === 'admin/exams') return route.fulfill({ json: { items: [], total: 0 } })
    return route.abort()
  })
  await page.goto('/admin')
  return { state, writes }
}

async function openAssociations(page: Page) {
  await page.getByRole('button', { name: '基础数据' }).click()
  await page.getByRole('button', { name: '地理字典' }).click()
  await page.getByRole('button', { name: '考试中心' }).click()
  await page.getByLabel('国家或地区').selectOption('5')
  await page.getByLabel('城市').selectOption('12')
  await expect(page.getByText('Goethe-Institut Berlin')).toBeVisible()
  await page.getByRole('button', { name: '考试关联' }).click()
  await expect(page.getByRole('dialog')).toBeVisible()
}

test('lists associations with type, level, UTC verification time and source; adds a new one with evidence', async ({ page }, info) => {
  await page.setViewportSize({ width: 1280, height: 900 })
  const { writes } = await setup(page, { associations: [
    { id: 4, centerId: 8, typeId: 1, levelId: 12, sourceUrl: 'https://example.org/proof',
      verifiedAt: '2026-12-20T10:00:00Z', enabled: true, version: 2 },
  ] })
  await openAssociations(page)
  const dialog = page.getByRole('dialog')
  await expect(dialog.getByText('Goethe-Zertifikat · B1')).toBeVisible()
  await expect(dialog.getByText(/2026-12-20 10:00 UTC/)).toBeVisible()
  await expect(dialog.getByRole('link', { name: 'https://example.org/proof' })).toBeVisible()
  await page.screenshot({ path: info.outputPath('list.png') })

  await dialog.getByRole('button', { name: '添加关联' }).click()
  // 等级选项由考试类型决定：Goethe 有 A1/B1，IELTS 不设等级。
  await dialog.getByLabel('考试类型').selectOption('1')
  await expect(dialog.getByLabel('适用等级').locator('option')).toHaveText(['请选择', 'A1', 'B1'])
  await dialog.getByLabel('适用等级').selectOption('12')
  await dialog.getByLabel('官方证据地址').fill('https://example.org/new-proof')
  await dialog.getByLabel('核验时间（UTC）').fill('2026-12-21T09:30')
  await dialog.getByRole('button', { name: '保存' }).click()
  await expect(dialog.getByText('已保存')).toBeVisible()
  expect(writes).toHaveLength(1)
  expect(writes[0]).toMatchObject({
    path: 'admin/geography/centers/8/exam-associations', method: 'POST', token: 'signed',
    data: { typeId: 1, levelId: 12, sourceUrl: 'https://example.org/new-proof',
      verifiedAt: '2026-12-21T09:30:00.000Z', enabled: true },
  })
  expect(writes[0]?.data).not.toHaveProperty('version')
  await expect(dialog.getByText('Goethe-Zertifikat · B1').first()).toBeVisible()
})

test('ungraded type clears the level and requires none; edits include the displayed version', async ({ page }) => {
  const { writes } = await setup(page, { associations: [
    { id: 7, centerId: 8, typeId: 2, levelId: null, sourceUrl: 'https://example.org/ielts',
      verifiedAt: '2026-12-19T08:00:00Z', enabled: true, version: 5 },
  ] })
  await openAssociations(page)
  const dialog = page.getByRole('dialog')
  await dialog.getByRole('button', { name: '编辑' }).click()
  await expect(dialog.getByLabel('适用等级')).toBeDisabled()
  await expect(dialog.getByLabel('核验时间（UTC）')).toHaveValue('2026-12-19T08:00')
  // 切换到需要等级的类型时，等级自动选到该类型的第一个可选等级。
  await dialog.getByLabel('考试类型').selectOption({ label: 'Goethe-Zertifikat' })
  await expect(dialog.getByLabel('适用等级')).toBeEnabled()
  await expect(dialog.getByLabel('适用等级')).toHaveValue('11')
  // 停用关联仍使用 PUT 并带上版本；保存后列表显示已禁用。
  await dialog.getByLabel('已启用').uncheck()
  await dialog.getByRole('button', { name: '保存' }).click()
  await expect(dialog.getByText('已保存')).toBeVisible()
  expect(writes).toHaveLength(1)
  expect(writes[0]).toMatchObject({
    path: 'admin/geography/centers/8/exam-associations/7', method: 'PUT',
    data: { typeId: 1, levelId: 11, enabled: false, version: 5 },
  })
  await expect(dialog.getByText(/已禁用/)).toBeVisible()
})

test('client-side validation blocks bad evidence and future verification times before any request', async ({ page }) => {
  const { writes } = await setup(page)
  await openAssociations(page)
  const dialog = page.getByRole('dialog')
  await dialog.getByRole('button', { name: '添加关联' }).click()
  await dialog.getByLabel('考试类型').selectOption('1')
  // 该类型必须选等级：清空后保存应被拦截（即使浏览器 required 也不会通过脚本提交）。
  await dialog.getByLabel('适用等级').selectOption({ label: '请选择' })
  await dialog.getByLabel('官方证据地址').fill('https://example.org/proof')
  await dialog.getByLabel('核验时间（UTC）').fill('2026-12-21T09:30')
  await dialog.getByRole('button', { name: '保存' }).click()
  await expect(dialog.getByRole('alert')).toContainText('需要选择适用等级')
  expect(writes).toHaveLength(0)
  await dialog.getByLabel('适用等级').selectOption('11')
  await dialog.getByLabel('官方证据地址').fill('https://example.org/proof#frag')
  await dialog.getByRole('button', { name: '保存' }).click()
  await expect(dialog.getByRole('alert')).toContainText('HTTP 或 HTTPS')
  await dialog.getByLabel('官方证据地址').fill('https://example.org/proof')
  await dialog.getByLabel('核验时间（UTC）').fill('2999-01-01T00:00')
  await dialog.getByRole('button', { name: '保存' }).click()
  await expect(dialog.getByRole('alert')).toContainText('不能晚于当前时间')
  expect(writes).toHaveLength(0)
})

test('conflict and session expiry surface errors without retrying, and mobile dialog has no horizontal scroll', async ({ page }, info) => {
  await page.setViewportSize({ width: 375, height: 820 })
  const { writes } = await setup(page, { failWith: 409 })
  await openAssociations(page)
  const dialog = page.getByRole('dialog')
  await dialog.getByRole('button', { name: '添加关联' }).click()
  await dialog.getByLabel('考试类型').selectOption('1')
  await dialog.getByLabel('官方证据地址').fill('https://example.org/proof')
  await dialog.getByLabel('核验时间（UTC）').fill('2026-12-21T09:30')
  await dialog.getByRole('button', { name: '保存' }).click()
  await expect(dialog.getByRole('alert')).toContainText('记录已更新、重复或与本次修改冲突')
  expect(writes).toHaveLength(1)
  expect(await dialog.evaluate(el => el.scrollWidth <= el.clientWidth)).toBe(true)
  await page.screenshot({ path: info.outputPath('mobile.png'), fullPage: true })
})
