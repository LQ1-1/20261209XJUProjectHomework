import test from 'node:test'
import assert from 'node:assert/strict'
import { registrationLink, sourceState, webLink } from '../src/public/exams/model.ts'
import { pageNumbers } from '../src/public/exams/pages.ts'

test('only explicit channels generate links and text addresses stay text', () => {
  assert.equal(registrationLink('ONLINE', 'https://example.org/apply'), 'https://example.org/apply')
  assert.equal(registrationLink('EMAIL', 'a+b@example.org'), 'mailto:a+b@example.org')
  assert.equal(registrationLink('PHONE', '+49 (123) 45-6'), 'tel:+49123456')
  assert.equal(registrationLink('ONLINE', null), null)
  assert.equal(registrationLink('EMAIL', 'a@example.org?subject=x'), null)
  assert.equal(registrationLink('EMAIL', 'a%0d%0a@example.org'), null)
  assert.equal(registrationLink('PHONE', '1-800-TEST'), null)
  for (const method of ['IN_PERSON', 'POSTAL', 'OTHER', 'UNKNOWN'] as const) {
    assert.equal(registrationLink(method, 'https://example.org/apply'), null)
  }
  for (const value of ['javascript:alert(1)', 'data:text/html,1', '//example.org',
    'https://user:secret@example.org', 'https://bad host', 'https://[', 'https:///host']) {
    assert.equal(webLink(value), null)
    assert.equal(registrationLink('ONLINE', value), null)
  }
})

test('summary distinguishes stale sources and respects review and archive priority', () => {
  const source = { url: 'https://example.org', lastVerifiedAt: '2026-10-01T12:00:00Z', stale: false }
  const current = { archived: false, freshness: 'FRESH', sources: [source] } as const
  const mixed = [source, { ...source, stale: true }]
  assert.equal(sourceState({ ...current, sources: [] }), 'noSources')
  assert.equal(sourceState({ ...current, sources: [source] }), 'fresh')
  assert.equal(sourceState({ ...current, sources: mixed, freshness: 'STALE' }), 'partlyStale')
  assert.equal(sourceState({ ...current, sources: mixed.slice(1), freshness: 'STALE' }), 'stale')
  assert.equal(sourceState({ ...current, sources: mixed, freshness: 'PENDING_REVIEW' }), 'pending')
  assert.equal(sourceState({ archived: true, sources: mixed, freshness: 'STALE' }), 'archived')
})

test('numeric navigation always includes both ends and the selected page within seven slots', () => {
  assert.deepEqual(pageNumbers(1, 1), [1])
  assert.deepEqual(pageNumbers(5, 10), [1, '…', 4, 5, 6, '…', 10])
  for (const total of [2, 5, 7, 8, 10, 1000000]) {
    for (const current of [1, Math.ceil(total / 2), total]) {
      const pages = pageNumbers(current, total)
      assert.ok(pages.length <= 7)
      assert.equal(pages[0], 1)
      assert.equal(pages.at(-1), total)
      assert.ok(pages.includes(current))
      const numbers = pages.filter(n => n !== '…')
      assert.deepEqual(numbers, [...new Set(numbers)].sort((a, b) => a - b))
    }
  }
})
