import assert from 'node:assert/strict'
import test from 'node:test'
import { adminTime, displayDate, registrationStart } from '../src/shared/dates.ts'
import { resolveLocale, resolveTheme } from '../src/shared/preferences.ts'

test('explicit preferences precede browser settings and unknown values fall back', () => {
  assert.equal(resolveLocale('en', 'zh-CN'), 'en')
  assert.equal(resolveLocale('zh-CN', 'en-GB'), 'zh-CN')
  assert.equal(resolveLocale(null, 'zh-Hans'), 'zh-CN')
  assert.equal(resolveLocale('de', 'zh-TW'), 'zh-CN')
  assert.equal(resolveLocale(null, 'fr-FR'), 'en')
  assert.equal(resolveTheme('invalid'), 'system')
  assert.equal(resolveTheme('dark'), 'dark')
})

test('local dates retain day and precision, even at a daylight saving boundary', () => {
  assert.equal(displayDate('2027-03-20', 'zh-CN'), '2027年3月20日')
  assert.equal(displayDate('2027-03-20', 'en'), '20 Mar 2027')
  assert.equal(registrationStart('2024-02-29', null, 'en'), '29 Feb 2024')
  assert.equal(registrationStart('2026-03-08', '00:01:59', 'en'), '8 Mar 2026 00:01')
  assert.throws(() => displayDate('2027-02-29', 'en'), RangeError)
})

test('technical timestamps use the requested zone or Shanghai by default', () => {
  assert.equal(adminTime('2026-12-13T16:02:59Z'), '2026-12-14 00:02')
  assert.equal(adminTime('2026-12-13T16:02:59Z', 'UTC'), '2026-12-13 16:02')
})
