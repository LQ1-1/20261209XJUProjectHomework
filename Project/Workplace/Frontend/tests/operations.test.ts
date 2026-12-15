import test from 'node:test'
import assert from 'node:assert/strict'
import { emptyWindow } from '../src/admin/exams/model.ts'
import { actions, correctionDraft, decision, needsZone } from '../src/admin/review/model.ts'
import { logQuery, filters, validPolicy } from '../src/admin/operations/model.ts'
import { existing, policy, preview } from './operations-fixture.ts'

test('only valid nationwide first-batch rows require a verified zone', () => {
  const p = preview('FIRST_BATCH')
  assert.equal(needsZone(p), true)
  assert.deepEqual(decision(p.task, 'REJECT', 'UTC'), { action: 'REJECT', version: 2, businessVersion: 7 })
  p.rows[0]!.valid = false
  assert.equal(needsZone(p), false)
  p.rows[0]!.valid = true
  p.rows[0]!.data.cityId = 7
  assert.equal(needsZone(p), false)
  assert.equal(needsZone(preview('BULK_MISSING')), false)
})

test('review decisions respect kind, eligibility and terminal states', () => {
  assert.deepEqual(actions(preview('MANUAL_CHECK')), ['APPROVE', 'CORRECT', 'DEFER'])
  assert.deepEqual(actions(preview('ANOMALY')), ['CORRECT', 'REJECT'])
  for (const k of ['MISSING', 'BULK_MISSING', 'FIRST_BATCH'] as const)
    assert.deepEqual(actions(preview(k)), ['APPROVE', 'REJECT'])
  const p = preview('CONFLICT')
  assert.ok(actions(p).includes('APPROVE'))
  p.current!.data.windows.push({ ...emptyWindow(), inheritable: true })
  assert.ok(!actions(p).includes('APPROVE'))
  p.rows[0]!.data.windows.push(emptyWindow())
  assert.ok(actions(p).includes('APPROVE'))
  p.task.reason = 'UNKNOWN_CITY'
  assert.ok(!actions(p).includes('APPROVE'))
  p.task.status = 'CANCELLED'
  assert.deepEqual(actions(p), [])
})

test('corrections preserve original versions and independent manual values', () => {
  const p = preview('CONFLICT')
  p.current!.data.windows.push({ ...emptyWindow(), inheritable: true })
  const copy = correctionDraft(p)
  assert.equal(copy.version, 3)
  assert.deepEqual(copy.sourceUrls, [p.batch!.url])
  assert.equal(copy.windows[0]?.inheritable, false)
  assert.equal(p.current!.data.windows[0]?.inheritable, true)
  assert.deepEqual(correctionDraft(preview('MANUAL_CHECK')), existing.data)
  assert.equal(correctionDraft(preview('ANOMALY')).version, undefined)
  const linked = correctionDraft(preview('ANOMALY'), existing)
  assert.equal(linked.status, 'RESCHEDULED')
  assert.equal(linked.examDateStart, '2027-04-05')
})

test('collection drill-down keeps online tests separate and log queries use UTC boundaries', () => {
  const params = new URLSearchParams(logQuery({ ...filters(9), from: '2026-12-01T01:02', status: ' failed ' }))
  assert.deepEqual(Object.fromEntries(params), {
    action: 'COLLECTION', category: 'COLLECTION', targetId: '9', status: 'FAILED', from: '2026-12-01T01:02:00.000Z',
  })
  assert.equal(logQuery(filters()), '')
})

test('retention bounds include the longest staging period', () => {
  assert.ok(validPolicy(policy))
  for (const days of [0, 29, 30.5, 36501]) assert.ok(!validPolicy({ ...policy, batchDays: days }))
  assert.ok(!validPolicy({ ...policy, publishedDays: 61 }))
  assert.ok(validPolicy({ ...policy, batchDays: 30 }))
})
