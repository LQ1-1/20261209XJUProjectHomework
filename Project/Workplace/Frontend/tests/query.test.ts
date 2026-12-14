import assert from 'node:assert/strict'
import test from 'node:test'
import { dimensions, emptyFilters, invalidRange, matchingFacets, parseQuery, queryString, type Facets } from '../src/public/filters/query.ts'

test('multi-select links round-trip all eight dimensions, dates, scope and pagination', () => {
  const q = parseQuery('?languageIds=1&brandIds=4,6&typeIds=1&levelIds=2&countryIds=11&cityIds=19&centerIds=24'
    + '&statuses=CANCELLED,SCHEDULED&examFrom=2028-02-29&examTo=2028-03-01'
    + '&registrationFrom=2027-01-01&registrationTo=2027-10-31&scope=ALL&sort=UPDATED_DESC&page=12&size=50', '100')
  assert.ok(dimensions.every(key => q.filters[key].length))
  assert.deepEqual(q.filters.brandIds, ['4', '6'])
  assert.equal(q.page, 12)
  assert.equal(q.size, 50)
  assert.equal(q.filters.examFrom, '2028-02-29')
  assert.deepEqual(parseQuery(queryString(q), null), q)
})

test('malformed values never reach the API and a stored size only serves as a fallback', () => {
  const q = parseQuery('?countryIds=1,-2,3,1&countryIds=4,bad,0&size=40&scope=unknown&statuses=HIDDEN,CANCELLED'
    + '&page=2147483648&examFrom=2027-02-29&sort=other&bad=foo', '10')
  assert.deepEqual(q.filters.countryIds, ['1','3','4'])
  assert.deepEqual(q.filters.statuses, ['CANCELLED'])
  assert.equal(q.filters.examFrom, '')
  assert.equal(q.page, 1)
  assert.equal(q.size, 10)
  assert.equal(q.scope, 'CURRENT')
  assert.equal(q.sort, 'EXAM_ASC')
  assert.ok(!queryString(q).includes('bad'))
  assert.equal(parseQuery('', 'wrong').size, 20)
})

test('independent date ranges accept open and equal bounds and reject reversed dates', () => {
  const f = parseQuery('examFrom=2027-03-20&registrationTo=2027-01-01', null).filters
  assert.equal(invalidRange(f), false)
  assert.equal(invalidRange({ ...f, examTo: f.examFrom }), false)
  assert.equal(invalidRange({ ...f, registrationFrom: '2027-02-01' }), true)
  assert.equal(invalidRange({ ...f, examTo: '2027-03-19' }), true)
})

test('only self-excluding counts survive a change in one dimension', () => {
  const filters = emptyFilters()
  const facets: Facets = {
    brandIds: { '3': 1 }, languageIds: {}, typeIds: {}, levelIds: {},
    countryIds: { '5': 2 }, cityIds: {}, centerIds: {}, statuses: {},
  }
  const next = { ...filters, brandIds: ['3'] }
  assert.deepEqual(matchingFacets(filters, next, facets), { brandIds: { '3': 1 } })
  assert.deepEqual(matchingFacets(filters, { ...next, cityIds: ['2'] }, facets), {})
  assert.deepEqual(matchingFacets(filters, { ...next, examFrom: '2027-01-01' }, facets), {})
})
