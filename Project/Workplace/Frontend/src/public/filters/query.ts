export const dimensions = [
  'languageIds', 'brandIds', 'typeIds', 'levelIds', 'countryIds', 'cityIds', 'centerIds', 'statuses',
] as const
export const statuses = ['SCHEDULED', 'RESCHEDULED', 'CANCELLED', 'POSTPONED'] as const
export const scopes = ['CURRENT', 'HISTORY', 'ALL'] as const
export const sorts = ['EXAM_ASC', 'EXAM_DESC', 'REGISTRATION_ASC', 'REGISTRATION_DESC', 'UPDATED_DESC'] as const
export const sizes = [10, 20, 50, 100] as const
const dates = ['examFrom', 'examTo', 'registrationFrom', 'registrationTo'] as const
export type Dimension = typeof dimensions[number]
export type Filters = Record<Dimension, string[]> & Record<typeof dates[number], string>
export type Facets = Record<Dimension, Record<string, number>>
export interface Query {
  filters: Filters
  scope: typeof scopes[number]
  sort: typeof sorts[number]
  page: number
  size: typeof sizes[number]
}

export function emptyFilters(): Filters {
  return {
    languageIds: [], brandIds: [], typeIds: [], levelIds: [],
    countryIds: [], cityIds: [], centerIds: [], statuses: [],
    examFrom: '', examTo: '', registrationFrom: '', registrationTo: '',
  }
}

export function invalidRange(f: Filters) {
  return Boolean((f.examTo && f.examFrom > f.examTo) ||
    (f.registrationTo && f.registrationFrom > f.registrationTo))
}

export function filterParams(filters: Filters) {
  const params = new URLSearchParams()
  for (const key of dimensions) {
    if (filters[key].length) params.set(key, filters[key].join(','))
  }
  for (const key of dates) {
    if (filters[key]) params.set(key, filters[key])
  }
  return params
}

// A facet count ignores selections in its own dimension. Keep only counts that
// are still valid while editing a draft or waiting for a debounced response.
export function matchingFacets(previous: Filters, next: Filters, facets: Facets): Partial<Facets> {
  if (dates.some(key => previous[key] !== next[key])) return {}
  const changed = dimensions.filter(key => previous[key].join(',') !== next[key].join(','))
  if (!changed.length) return facets
  const [key] = changed
  return key && changed.length === 1 ? { [key]: facets[key] } : {}
}

export function queryString(q: Query) {
  const params = filterParams(q.filters)
  params.set('scope', q.scope)
  params.set('sort', q.sort)
  params.set('page', String(q.page))
  params.set('size', String(q.size))
  return params.toString()
}

function validDate(value: string) {
  if (!/^[1-9]\d{3}-\d{2}-\d{2}$/.test(value)) return false
  const date = new Date(value + 'T00:00:00Z')
  return Number.isFinite(date.valueOf()) && date.toISOString().startsWith(value)
}

export function parseQuery(search: string, savedSize: string | null): Query {
  const params = new URLSearchParams(search)
  const filters = emptyFilters()
  for (const key of dimensions) {
    const values = params.getAll(key).flatMap(group => group.split(','))
    filters[key] = [...new Set(values.filter(value => key === 'statuses'
      ? statuses.some(s => s === value)
      : /^[1-9]\d*$/.test(value) && Number.isSafeInteger(Number(value))))]
  }
  for (const key of dates) {
    const value = params.get(key)
    if (value && validDate(value)) filters[key] = value
  }
  const page = params.get('page') ?? ''
  return {
    filters,
    page: /^[1-9]\d*$/.test(page) && Number(page) <= 2147483647 ? Number(page) : 1,
    size: sizes.find(n => String(n) === params.get('size'))
      ?? sizes.find(n => String(n) === savedSize) ?? 20,
    sort: sorts.find(s => s === params.get('sort')) ?? 'EXAM_ASC',
    scope: scopes.find(s => s === params.get('scope')) ?? 'CURRENT',
  }
}
