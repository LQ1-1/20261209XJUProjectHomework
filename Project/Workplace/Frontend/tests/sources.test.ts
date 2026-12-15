import { test } from 'node:test'
import assert from 'node:assert/strict'
import {
  blocked, buildDraft, differences, mergeSettings, remaining, testStatus, validUrl, verified,
  type Permission, type Scope, type Snapshot, type Template,
} from '../src/admin/sources/model.ts'

const template: Template = { id: 'schedule', version: 2, defaults: {
  requestUrl: 'https://example.invalid/schedule?country=DE', countryFilter: 'DE', format: 'HTML',
  datePattern: 'uuuu-MM-dd', timezone: 'Europe/Berlin', rules: { rows: '.exam', date: 'time' },
} }
const scope: Scope = { id: 5, countryId: 3, typeId: 1, enabled: true, intervalDays: 7, version: 0 }
const now = Date.parse('2028-01-01T00:00:00Z')
const grant: Permission = {
  id: 8, targetHash: 'target', access: true, extract: true, storage: true, display: true,
  reviewedAt: new Date(now).toISOString(), reviewedBy: 1, minimumDays: 7, expiresAt: null, revokedAt: null,
  evidence: 'fixture', restrictions: 'fixture',
}
const config: Snapshot = {
  input: buildDraft('Test', '', template.defaults, template), settings: template.defaults,
  hash: 'current', targetHash: 'target', onlineTest: null, permissionId: 8,
}

test('custom requests keep their parameter order and do not inherit an official citation URL', () => {
  const url = 'https://example.invalid/schedule?country=DE&x=1&x=2'
  const draft = buildDraft('Test', '', { ...template.defaults, requestUrl: url })
  assert.equal(draft.custom?.requestUrl, url)
  assert.equal(draft.templateId, null)
  assert.equal(validUrl(url), true)
  for (const value of ['https://name@example.org', 'file:///example', 'https://example.org/#top']) {
    assert.equal(validUrl(value), false)
  }
})

test('template defaults stay separate from overrides, including null fields returned by the server', () => {
  const settings = mergeSettings(template.defaults, { timezone: null, rules: { date: 'time::attr(datetime)' } })
  assert.equal(settings.timezone, 'Europe/Berlin')
  assert.equal(settings.rules.rows, '.exam')
  assert.deepEqual(differences(template.defaults, settings), [
    { key: 'rules.date', before: 'time', after: 'time::attr(datetime)' },
  ])
  assert.deepEqual(buildDraft('Test', '', settings, template).custom, { rules: { date: 'time::attr(datetime)' } })
  assert.equal(config.input.custom, null)
  assert.equal(template.defaults.rules.date, 'time')
})

test('permission requires the current target, four approvals and an unexpired scope-compatible interval', () => {
  assert.equal(blocked(scope, config, grant, now), '')
  assert.equal(blocked({ ...scope, enabled: false }, config, grant, now), 'scopeOff')
  assert.equal(blocked(scope, config, { ...grant, targetHash: 'prior' }, now), 'unreviewed')
  assert.equal(blocked(scope, config, { ...grant, minimumDays: 8 }, now), 'tooFrequent')
  assert.equal(blocked(scope, config, { ...grant, expiresAt: new Date(now).toISOString() }, now), 'expiredGrant')
  for (const field of ['access', 'extract', 'storage', 'display']) {
    assert.equal(blocked(scope, config, { ...grant, [field]: false }, now), 'noPermission')
  }
})

test('only a positive online result for the current configuration permits publication', () => {
  const onlineTest = { hash: 'current', testedAt: new Date(now).toISOString(), outcome: 'RECORDS' as const }
  assert.equal(verified(config), false)
  assert.equal(verified({ ...config, onlineTest }), true)
  assert.equal(verified({ ...config, onlineTest: { ...onlineTest, outcome: 'CONFIRMED_EMPTY' } }), true)
  assert.equal(verified({ ...config, onlineTest: { ...onlineTest, outcome: 'FAILED' } }), false)
  assert.equal(testStatus({ ...config, hash: 'changed', onlineTest }), 'untested')
})

test('cooldown displays elapsed hours across days and rounds up until the server boundary', () => {
  const access = { lastAttemptAt: null, lastSuccessAt: null, lastHttpStatus: 429, nextAllowedAt: '2028-01-03T00:01:00Z' }
  assert.equal(remaining(access, now), '48:01:00')
  assert.equal(remaining(access, Date.parse(access.nextAllowedAt) - 1), '00:00:01')
  assert.equal(remaining(access, Date.parse(access.nextAllowedAt)), '')
  assert.equal(remaining(null, now), '')
})
