import test from 'node:test'
import assert from 'node:assert/strict'
import {
  associationPayload, associationRow, emptyAssociation, levelOptions, toLocalUtc, validateAssociation,
  type Association,
} from '../src/admin/catalog/associations.ts'

const goethe = { levelIds: [1, 2, 3] }
const ielts = { levelIds: [] }
const levels = [{ id: 1, name: 'A1' }, { id: 2, name: 'B1' }, { id: 3, name: 'C2' }, { id: 9, name: 'Other' }]

function valid(overrides: Partial<ReturnType<typeof emptyAssociation>> = {}) {
  return { ...emptyAssociation(), typeId: 1, levelId: 2, sourceUrl: 'https://example.org/proof',
    verifiedAt: '2026-01-01T10:00', ...overrides }
}

test('level options follow the exam type and stay empty for ungraded types', () => {
  assert.deepEqual(levelOptions(goethe, levels).map(l => l.id), [1, 2, 3])
  assert.deepEqual(levelOptions(ielts, levels), [])
  assert.deepEqual(levelOptions(undefined, levels), [])
})

test('validation matches the API: type, level, URL and verification time', () => {
  assert.equal(validateAssociation(valid(), goethe), '')
  assert.equal(validateAssociation(valid({ typeId: null }), goethe), 'invalid')
  assert.equal(validateAssociation(valid({ typeId: 99 }), undefined), 'invalid')
  // 不分等级的类型不能带等级；需要等级的类型必须给出属于该类型的等级。
  assert.equal(validateAssociation(valid({ typeId: 2, levelId: 2 }), ielts), 'levelMismatch')
  assert.equal(validateAssociation(valid({ levelId: null }), goethe), 'levelRequired')
  assert.equal(validateAssociation(valid({ levelId: 9 }), goethe), 'levelMismatch')
  assert.equal(validateAssociation(valid({ sourceUrl: '' }), goethe), 'invalidSource')
  assert.equal(validateAssociation(valid({ sourceUrl: 'javascript:alert(1)' }), goethe), 'invalidSource')
  assert.equal(validateAssociation(valid({ sourceUrl: 'https://example.org/a#frag' }), goethe), 'invalidSource')
  assert.equal(validateAssociation(valid({ verifiedAt: '' }), goethe), 'verifiedMissing')
  assert.equal(validateAssociation(valid({ verifiedAt: 'not-a-date' }), goethe), 'verifiedMissing')
  assert.equal(validateAssociation(valid({ verifiedAt: '2026-02-31T10:00' }), goethe), 'verifiedMissing')
  assert.equal(validateAssociation(valid({ verifiedAt: '2999-01-01T00:00' }), goethe), 'verifiedFuture')
})

test('form rows convert to API payloads with UTC instants and a version only when editing', () => {
  const row = valid({ verifiedAt: '2026-01-01T10:00' })
  assert.deepEqual(associationPayload(row), {
    typeId: 1, levelId: 2, sourceUrl: 'https://example.org/proof',
    verifiedAt: '2026-01-01T10:00:00.000Z', enabled: true,
  })
  const existing: Association = {
    id: 4, centerId: 8, typeId: 1, levelId: 2, sourceUrl: 'https://example.org/proof',
    verifiedAt: '2026-01-01T10:00:00Z', enabled: false, version: 3,
  }
  const edit = associationRow(existing)
  assert.equal(edit.verifiedAt, '2026-01-01T10:00')
  assert.equal(edit.enabled, false)
  assert.deepEqual(associationPayload(edit, existing), {
    typeId: 1, levelId: 2, sourceUrl: 'https://example.org/proof',
    verifiedAt: '2026-01-01T10:00:00.000Z', enabled: false, version: 3,
  })
  // 未选类型或未填核验时间时不构造请求体。
  assert.equal(associationPayload(valid({ typeId: null })), null)
  assert.equal(associationPayload(valid({ verifiedAt: '' })), null)
})

test('server instants render as UTC datetime-local text', () => {
  assert.equal(toLocalUtc('2026-01-01T10:00:00Z'), '2026-01-01T10:00')
  assert.equal(toLocalUtc('2026-01-01T10:00:00.123Z'), '2026-01-01T10:00')
  assert.equal(toLocalUtc('invalid'), '')
})
