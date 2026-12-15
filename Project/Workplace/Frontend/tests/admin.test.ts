import { test } from 'node:test'
import assert from 'node:assert/strict'
import { validPassword } from '../src/admin/access/session.ts'
import { emptyExam, emptyWindow, payload, validate } from '../src/admin/exams/model.ts'
import { display } from '../src/admin/catalog/model.ts'

function national() {
  return { ...emptyExam(), typeId: 2, countryId: 1, timezone: 'Europe/Berlin',
    examDateStart: '2028-06-07', sourceUrls: ['https://example.org/exams'] }
}

test('temporary passwords respect the UTF-8 byte limit and reject blanks', () => {
  assert.equal(validPassword('x'.repeat(11)), false)
  assert.equal(validPassword(' '.repeat(12)), false)
  assert.equal(validPassword('文'.repeat(24)), true)
  assert.equal(validPassword('文'.repeat(25)), false)
})

test('dictionary names fall back to the local then English name', () => {
  const row = { id: 3, version: 0, enabled: true, code: null, timezone: null,
    names: { en: 'Munich', local: 'München', zh: null, de: 'München' } }
  assert.equal(display(row, 'zh-CN'), 'München')
  assert.equal(display(row, 'en'), 'Munich')
  assert.equal(display({ ...row, names: { ...row.names, local: null } }, 'zh-CN'), 'Munich')
})

test('manual edits preserve versions and omit hidden registration dates without inventing times', () => {
  const draft = national()
  draft.windows.push({ ...emptyWindow(), slotKey: 'a', openingMode: 'FIXED_DATE', startDate: '2028-01-01', startTime: '' })
  draft.windows.push({ ...emptyWindow(), slotKey: 'b', openingMode: 'ROLLING', startDate: '2028-02-02', startTime: '11:35' })
  const body = payload({ ...draft, cityId: 4, version: 0 })
  assert.equal(body.version, 0)
  assert.equal(body.timezone, null)
  assert.equal(body.published, false)
  assert.deepEqual(body.windows.map(w => [w.startDate, w.startTime, w.timezone, w.inheritable]),
    [['2028-01-01', null, null, false], [null, null, null, false]])
  assert.equal(draft.windows[1]?.startTime, '11:35')
})

test('manual validation distinguishes source, schedule and window conflicts', () => {
  const draft = national()
  assert.equal(validate(draft), '')
  assert.equal(validate({ ...draft, timezone: null }), 'invalid')
  assert.equal(validate({ ...draft, sourceUrls: ['https://user@example.org/'] }), 'invalidSource')
  assert.equal(validate({ ...draft, examDateStart: '2028-06-08' }, draft), 'reschedule')
  assert.equal(validate({ ...draft, examDateStart: '2028-06-08', status: 'RESCHEDULED' }, draft), '')
  const window = { ...emptyWindow(), slotKey: 'public' }
  assert.equal(validate({ ...draft, windows: [window, window] }), 'duplicateSlot')
  assert.equal(validate({ ...draft, windows: [{ ...window, startDate: '2029-01-01' }] }), 'late')
})
