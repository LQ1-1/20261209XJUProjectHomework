import test from 'node:test'
import assert from 'node:assert/strict'
import {
  centerSessionsHref, classifyFailure, dedupeCards, describeQuery, filterHref, groupCenters, initialCards,
  loadSession, saveSession, clearSession, turnQueryParams, type CenterItem, type TurnResponse, type StoredMessage,
} from '../src/public/rezeption/model.ts'
import type { SessionCard } from '../src/public/exams/model.ts'

const card = (id: number) => ({ exam: { id, examName: 'Test', level: null, countryId: 5, country: 'DE',
  cityId: 12, city: 'Munich', center: 'Centre', status: 'SCHEDULED', examDateStart: '2027-03-20',
  examDateEnd: null, earliest: null, originalStart: null, originalEnd: null }, windows: [], sources: [],
  archived: false, freshness: 'FRESH' }) as unknown as SessionCard

test('query snapshots encode only confirmed conditions with fixed page settings', () => {
  const params = turnQueryParams({
    typeIds: ['3'], levelIds: ['7'], countryIds: ['5'], examFrom: '2027-03-01', examTo: '2027-03-31',
    registrationFrom: null, registrationTo: null,
  })
  assert.equal(params.get('typeIds'), '3')
  assert.equal(params.get('levelIds'), '7')
  assert.equal(params.get('countryIds'), '5')
  assert.equal(params.get('examFrom'), '2027-03-01')
  assert.equal(params.has('registrationFrom'), false)
  assert.equal(params.get('scope'), 'CURRENT')
  assert.equal(params.get('sort'), 'EXAM_ASC')
  assert.equal(params.get('page'), '1')
  assert.equal(params.get('size'), '10')
  assert.equal(turnQueryParams({ typeIds: ['3'] }, 2).get('page'), '2')
})

test('filter jump keeps confirmed conditions but drops chat paging settings', () => {
  assert.equal(filterHref(null), '/')
  assert.equal(filterHref({ typeIds: ['3'], cityIds: ['9'], examFrom: '2027-03-01' }),
    '/?typeIds=3&cityIds=9&examFrom=2027-03-01')
  assert.equal(filterHref({ countryIds: ['5'] }), '/?countryIds=5')
})

test('centre session links pin centre, city and country, and drop dates only when requested', () => {
  const query = { typeIds: ['3'], levelIds: ['7'], countryIds: ['5'], cityIds: ['9'], examFrom: '2027-03-01' }
  const item = { centerId: 8, cityId: 9, countryId: 5 }
  const kept = new URL('http://x' + centerSessionsHref(query, item, { keepDates: true }))
  assert.equal(kept.searchParams.get('centerIds'), '8')
  assert.equal(kept.searchParams.get('cityIds'), '9')
  assert.equal(kept.searchParams.get('countryIds'), '5')
  assert.equal(kept.searchParams.get('examFrom'), '2027-03-01')
  const relaxed = new URL('http://x' + centerSessionsHref(query, item, { keepDates: false }))
  assert.equal(relaxed.searchParams.has('examFrom'), false)
  assert.equal(relaxed.searchParams.get('typeIds'), '3')
})

test('first batch shows five cards and caches the rest of the page, deduplicating by session id', () => {
  const items = Array.from({ length: 10 }, (_, i) => card(i + 1))
  const response = { kind: 'EXAMS', message: '', context: null, total: 24, page: 1, size: 10, items } as TurnResponse
  const { visible, rest } = initialCards(response)
  assert.equal(visible.length, 5)
  assert.equal(rest.length, 5)
  assert.deepEqual(visible.map(c => c.exam.id), [1, 2, 3, 4, 5])
  assert.deepEqual(rest.map(c => c.exam.id), [6, 7, 8, 9, 10])
  const merged = dedupeCards([card(1), card(2)], [card(2), card(3), card(1), card(4)])
  assert.deepEqual(merged.map(c => c.exam.id), [1, 2, 3, 4])
})

test('condition labels use directory names in the current language and keep date ranges', () => {
  const directory = {
    languageIds: [], brandIds: [], typeIds: [{ id: '3', name: 'Goethe-Zertifikat' }],
    levelIds: [{ id: '7', name: 'B1' }], countryIds: [{ id: '5', name: '德国' }],
    cityIds: [{ id: '9', name: '柏林' }], centerIds: [], statuses: [],
  }
  assert.deepEqual(describeQuery({ typeIds: ['3'], levelIds: ['7'], countryIds: ['5'], cityIds: ['9'],
    examFrom: '2027-03-01', examTo: '2027-03-31' }, directory),
  ['Goethe-Zertifikat', 'B1', '德国', '柏林', '2027-03-01 – 2027-03-31'])
  assert.deepEqual(describeQuery({}, directory), [])
  assert.deepEqual(describeQuery({ levelIds: ['99'] }, directory), ['#99'])
})

test('centre items group by city and keep API order', () => {
  const make = (centerId: number, cityId: number, cityName: string): CenterItem => ({
    centerId, name: 'C' + centerId, cityId, cityName, countryId: 5, countryName: '德国',
    officialUrl: null, sessionAvailability: 'NO_CURRENT_SESSIONS',
    evidence: { sessionId: null, sourceUrl: null, verifiedAt: null },
  })
  const groups = groupCenters([make(1, 9, '柏林'), make(2, 10, '慕尼黑'), make(3, 9, '柏林')])
  assert.deepEqual(groups.map(g => [g.cityName, g.items.map(i => i.centerId)]), [['柏林', [1, 3]], ['慕尼黑', [2]]])
})

test('failures map to distinct UI states and keep request ids', () => {
  assert.deepEqual(classifyFailure(429, 'AI_BUSY'), { kind: 'busy', status: 429, code: 'AI_BUSY' })
  assert.equal(classifyFailure(504, 'AI_TIMEOUT').kind, 'timeout')
  assert.equal(classifyFailure(502, 'AI_OUTPUT_INVALID').kind, 'output')
  assert.equal(classifyFailure(503, 'QUERY_UNAVAILABLE').kind, 'unavailable')
  assert.equal(classifyFailure(400, 'INVALID_REQUEST').kind, 'invalid')
  assert.equal(classifyFailure(403, 'FORBIDDEN').kind, 'csrf')
  assert.equal(classifyFailure(0, 'NETWORK_ERROR').kind, 'network')
  assert.equal(classifyFailure(500, 'AI_TIMEOUT', 'req-1').requestId, 'req-1')
  assert.equal(classifyFailure(500, '').kind, 'unknown')
})

test('session storage restores messages, marks interrupted turns and tolerates corruption', () => {
  const store = new Map<string, string>()
  const storage = {
    getItem: (key: string) => store.get(key) ?? null,
    setItem: (key: string, value: string) => { store.set(key, value) },
    removeItem: (key: string) => { store.delete(key) },
  } as unknown as Storage
  const messages: StoredMessage[] = [
    { role: 'user', text: '德国的 Goethe', context: null },
    { role: 'assistant', text: '', response: { kind: 'CLARIFY', message: '请选择考试等级。', context: { pending: 'LEVEL' },
      field: 'LEVEL', options: [{ id: 7, name: 'B1' }] } },
    { role: 'user', text: 'B1', context: { pending: 'LEVEL' } },
  ]
  saveSession(storage, messages)
  const restored = loadSession(storage)
  assert.equal(restored.length, 4)
  assert.equal(restored[1]?.response?.kind, 'CLARIFY')
  assert.equal(restored[1]?.response?.options?.[0]?.name, 'B1')
  // 未完成的最后一轮保留提问，并补上重试占位。
  const interrupted = restored.at(-1)
  assert.equal(interrupted?.role, 'assistant')
  assert.equal(interrupted?.failed?.code, 'INTERRUPTED')
  assert.equal(interrupted?.failed?.retryText, 'B1')
  clearSession(storage)
  assert.deepEqual(loadSession(storage), [])
  store.set('examtracker.rezeption', '{bad json')
  assert.deepEqual(loadSession(storage), [])
  assert.deepEqual(loadSession(undefined), [])
  // 存储写入失败时不应抛出。
  const failing = { setItem() { throw new Error('quota') } } as unknown as Storage
  assert.doesNotThrow(() => saveSession(failing, messages))
})
